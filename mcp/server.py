"""Local stdio MCP adapter. Only reads the chosen meal export and prepares Android requests."""
from __future__ import annotations

from datetime import date, datetime, timezone
import json
import os
from pathlib import Path
from uuid import uuid4
from mcp.server.fastmcp import FastMCP
from pydantic import BaseModel, Field, ConfigDict

mcp = FastMCP("MiraFit")

class Portion(BaseModel):
    model_config = ConfigDict(allow_inf_nan=False, extra="forbid")
    food: str
    amount: float = Field(gt=0, le=1e8)
    unit: str
    edible: float = Field(gt=0, le=100, default=100)

class Nutrition(BaseModel):
    model_config = ConfigDict(allow_inf_nan=False, extra="forbid")
    kcal: float = Field(ge=0)
    protein: float = Field(ge=0)
    carbs: float = Field(ge=0)
    fat: float = Field(ge=0)
    fiber: float | None = Field(default=None,ge=0)

def snapshot():
    p = Path(os.environ["MIRAFIT_EXPORT"])
    d = json.loads(p.read_text(encoding="utf-8"))
    if d["version"] != 1:
        raise ValueError("Unsupported export")
    d["as_of"] = datetime.fromtimestamp(p.stat().st_mtime, timezone.utc).isoformat()
    return d

def prepare(op, **fields):
    raw = json.dumps(dict(id=uuid4().hex,op=op,**fields),allow_nan=False,separators=(",",":"))
    if len(raw)>24000:
        raise ValueError("Request too large")
    return {"status":"Prepared only. Paste in Settings → Mira requests and review before applying. Reuse the same request for retries.","request":raw}

def portions(d, parts):
    available = {f["key"]:f for f in d["foods"] if not f.get("deleted")}
    if not parts:
        raise ValueError("Add at least one food")
    for p in parts:
        if p.food not in available:
            raise ValueError(f"Unknown food ID {p.food!r}. Look it up with search_food")
        units=available[p.food]["units"]
        if p.unit not in units:
            raise ValueError(f"{p.food!r} has no unit {p.unit!r}, only "+", ".join(units))
    return [p.model_dump() for p in parts]

def entry(d, key):
    """The entry as it is in the export. The phone refuses the request when it was changed since."""
    found = next((e for e in d["log"] if e["key"]==key),None)
    if found is None:
        raise ValueError("Unknown entry ID")
    return found

@mcp.tool()
def search_food(query: str):
    """Look up foods and recipe portions in the selected export."""
    d=snapshot()
    return {"as_of":d["as_of"],"categories":d["categories"],"matches":[f for f in d["foods"] if not f.get("deleted") and query.casefold() in f["name"].casefold()]}

@mcp.tool()
def get_nutrition_summary(start:date,end:date,category:str|None=None):
    """Return matching entries, intake and day coverage from the last export only."""
    d=snapshot()
    if end<start or category is not None and category not in d["categories"]:
        raise ValueError("Invalid dates or category")
    entries=[e for e in d["log"] if start<=date.fromisoformat(e["date"])<=end and
             (not category or category==d["categories"][e["category"]])]
    totals={k:round(sum(e["n"][k] for e in entries),3) for k in ("kcal","protein","fat","carbs")}
    for flag, key in [(1, "protein"), (2, "carbs"), (4, "fat")]:
        if any(e["n"].get("missing",0) & flag for e in entries):
            totals[key]=None
    # An unknown amount of fiber makes the sum unknown too.
    fiber=[e["n"].get("fiber") for e in entries]
    totals["fiber"]=None if None in fiber else round(sum(fiber),3)
    return dict(as_of=d["as_of"],totals=totals,logged_days=len(set(e["date"] for e in entries)),
                complete_days=[v for v in d["complete"] if start<=date.fromisoformat(v)<=end],entries=entries)

@mcp.tool()
def log_meal(day:date,category:str,parts:list[Portion],correct_entry:str|None=None):
    """Prepare a new diary entry or replacement for phone review."""
    d=snapshot()
    if category not in d["categories"] or len(parts)>40:
        raise ValueError("Check category or quantity of parts")
    fields=dict(date=str(day),category=category,parts=portions(d,parts))
    if not correct_entry:
        return prepare("log",**fields)
    if len(parts)!=1:
        raise ValueError("A correction has one part")
    return prepare("correct",target=correct_entry,expected=entry(d,correct_entry),**fields)

@mcp.tool()
def create_recipe(name:str,parts:list[Portion],count:float,unit:str,grams:float|None=None):
    """Prepare a nested recipe, using the weight of the whole cooked edible yield if measured."""
    if unit.strip().lower() in ("batch","g","oz"):
        raise ValueError("Name the unit after a portion, such as serving or pack. The weight goes in grams")
    if not name.strip() or not count>0 or not unit.strip() or grams is not None and grams<=0:
        raise ValueError("Check yield")
    return prepare("recipe",name=name,parts=portions(snapshot(),parts),count=count,unit=unit,grams=grams)

@mcp.tool()
def create_food(name:str,count:float,unit:str,nutrition:Nutrition,source:str):
    """Prepare a food with a stated source and nutrition for its reference quantity."""
    if not name.strip() or not unit.strip() or count<=0 or not source.strip():
        raise ValueError("Missing serving or label details")
    return prepare("food",name=name,count=count,unit=unit,nutrition=nutrition.model_dump(),source=source)

@mcp.tool()
def remove_entry(entry_id:str):
    """Prepare removal of an exact entry for confirmation in the app."""
    return prepare("remove",target=entry_id,expected=entry(snapshot(),entry_id))

if __name__=="__main__":
    mcp.run(transport="stdio")

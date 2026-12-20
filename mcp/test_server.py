"""Round trip over stdio with synthetic data, including a rejected edit."""
import asyncio
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client

async def run():
    with TemporaryDirectory() as tmp:
        path=Path(tmp)/"example.json"
        part=dict(food="cup",unit="cup",amount=2)
        day="2026-12-18"
        label=dict(kcal=60,protein=2,fat=2,carbs=8)
        diary=dict(version=1,foods=[dict(key="cup",name="Coffee",units={"cup":1},n=label)],
                   log=[dict(date=day,category=0,n=label,key="test-entry")],categories=["Breakfast"],complete=[day])
        diary["foods"].append(dict(key="old",name="Old meal",units={"portion":1},n=label,deleted=True))
        path.write_text(json.dumps(diary))
        server=StdioServerParameters(command=sys.executable,args=[str(Path(__file__).with_name("server.py"))],
                                     env={"MIRAFIT_EXPORT":str(path)})
        async with stdio_client(server) as (rx,tx), ClientSession(rx,tx) as client:
            await client.initialize()
            assert len((await client.list_tools()).tools)==6
            async def check(tool, **args):
                result=await client.call_tool(tool,args)
                assert not result.isError, result
                return json.loads(result.content[0].text)
            assert (await check("search_food",query="coffee"))["matches"][0]["key"]=="cup"
            assert (await check("get_nutrition_summary",start=day,end=day))["totals"]["kcal"]==60
            assert not (await check("search_food",query="old meal"))["matches"]
            rejected=await client.call_tool("log_meal",dict(day=day,category="Breakfast",parts=[dict(food="old",unit="portion",amount=1)]))
            assert rejected.isError
            for op,tool,args in [
                ("food","create_food",dict(name="product",count=1,unit="pack",nutrition=label,source="label")),
                ("recipe","create_recipe",dict(name="Two cups",parts=[part],count=2,unit="glass")),
                ("log","log_meal",dict(day=day,category="Breakfast",parts=[part])),
                ("correct","log_meal",dict(day=day,category="Breakfast",parts=[part],correct_entry="test-entry")),
                ("remove","remove_entry",dict(entry_id="test-entry"))]:
                res=await check(tool,**args)
                assert json.loads(res["request"])["op"]==op
            assert (await client.call_tool("remove_entry",{"entry_id":"missing"})).isError
            assert json.loads(path.read_text())==diary
            diary["log"][0]["n"]=dict(label, missing=6)
            path.write_text(json.dumps(diary))
            values=(await check("get_nutrition_summary",start=day,end=day))["totals"]
            assert values==dict(kcal=60,protein=2,carbs=None,fat=None)
    print("PASS • 6 tools, correction, invalid ID, missing nutrients, deleted meal exclusion and unchanged file")

if __name__=="__main__":
    asyncio.run(run())

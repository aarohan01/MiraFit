"""Regenerate the offline subset from USDA FDC SR Legacy 04/2018 CSV download.

python3 catalog.py FoodData_Central_sr_legacy_food_csv_2018-04.zip

A line is the FDC id, the name, calories, protein, carbs, fat, and fiber of 100 g, and the units with their grams, such as
"cup=158;slice=14". Every weight comes from the table. Only the short names of the units are made here. Left out are
weights and pounds, which need no table, packages and whole roasts, what raw meat yields after cooking, and portions that
can't be told apart without their exact size.
"""
import csv,io,re,sys,zipfile
from collections import defaultdict
from pathlib import Path
archive=zipfile.ZipFile(sys.argv[1])
def source(name):
    key=next(n for n in archive.namelist() if n.endswith('/'+name+'.csv'))
    return csv.DictReader(io.TextIOWrapper(archive.open(key),encoding='utf-8-sig'))
codes=['1008','1003','1005','1004','1079']
index={r["id"]:r for r in source('nutrient')}
assert [index[c]['unit_name'].lower() for c in codes]==['kcal','g','g','g','g']
nut=defaultdict(dict)
for v in source('food_nutrient'):
    if v['nutrient_id'] in codes and v['amount']:
        nut[v['fdc_id']][v['nutrient_id']]=v['amount']

SIZES=['extra small','small','medium','large','extra large']
SIZE='|'.join(sorted(SIZES,key=len,reverse=True))+'|jumbo|mini|miniature|regular'
VOLUMES={'cup':'cup','tablespoon':'tbsp','tbsp':'tbsp','teaspoon':'tsp','tsp':'tsp','fl oz':'fl oz'}
SOLD_IN='can|jar|bottle|bag|packet|envelope|pouch|carton'
LEFT_OUT=re.compile(r'\b(lbs?|pounds?|oz|ounces?|quarts?|gallon|pint|liter|cubic|recipe|packages?|pkg|box|roast|carcass|chicken|'
    r'turkey|bird|duck|goose|guinea|capon|portion|order|nfs|nlea|ml|g|grams?|kg|prepared|unprepared|undiluted|container|rack|'
    r'primal|loaf|sheet|dash|spray|refuse|shank|hindshank|trotter|bottom|individual|frozen|drink|balls)\b')
ONE={'leaves':'leaf','halves':'half','berries':'berry','raspberries':'raspberry','cherries':'cherry','patties':'patty','pattie':'patty','fries':'fry',
    'pastries':'pastry','candies':'candy','anchovies':'anchovy','radishes':'radish','sandwiches':'sandwich','peaches':'peach'}
def one(word):
    if word in ONE: return ONE[word]
    return word[:-1] if len(word)>3 and word.endswith('s') and not word.endswith(('ss','us','is')) else word
def unit_of(text):
    """What MiraFit calls a portion of the table, or None when it can't be used as a unit."""
    full=' '.join(text.lower().split())
    if 'yield' in full or 'refuse' in full: return None
    bare=' '.join(re.sub(r'\([^)]*\)?',' ',full).replace(' ,',',').split()).strip(' ,')
    if re.match(r'(nlea )?serving\b',bare): return None if 'servings per' in full else 'serving'
    volume=re.match(r'(fl oz|cup|tbsp|tablespoon|tsp|teaspoon)s?\b[ ,]*(.*)$',bare)
    if volume:
        unit,how=VOLUMES[volume[1]],volume[2].strip(' ,')
        if how in ('','8 fl oz','not packed'): return unit
        usable=unit!='fl oz' and len(how)<=22 and not re.search(r'[\d"]|prepared|serving|\bdry\b',how)
        return unit+', '+how if usable else None
    if LEFT_OUT.search(bare) or re.search(r'[\d"/%+]',bare): return None
    sold=re.match(r'('+SOLD_IN+r')\b',bare)
    if sold: return sold[1]
    words=re.sub(r'^each ','',bare).split(' ')
    if words[0] in words[1:]: words=words[1:]
    words[0]=one(words[0])
    bare=' '.join(words).replace(', whole','')
    size=re.fullmatch(r'(.+?),? ('+SIZE+r')( size)?',bare)
    if size: bare=size[2]+' '+size[1]
    bare=re.sub(r'^('+SIZE+r') (whole|size|one)$',r'\1',bare)
    bare={'large extra':'extra large','small extra':'extra small','inch sub':'inch of sub'}.get(bare,bare)
    if bare in ('piece','item','each','unit','whole','piece whole'): return 'unit'
    return bare if 2<len(bare)<=24 else None
def number(x):
    return format(x,'.5g')
def units_of(rows,key,name):
    """The units of a food with their grams: one volume, since the others follow from it, then pieces, then a serving."""
    grams={}
    for text,amount,weight in rows:
        unit=unit_of(text)
        if unit and amount>0 and 0<weight/amount<=1500: grams.setdefault(unit,weight/amount)
    if 'meat only' in name.lower() or any('without skin' in u for u in grams):
        grams={u:w for u,w in grams.items() if 'with skin' not in u}
    plain=[u for u in ('cup','tbsp','tsp','fl oz') if u in grams][:1]
    if plain==['fl oz'] and not 20<grams['fl oz']<60: plain=[]
    # A cup of slices that weighs what a plain cup weighs, says nothing new.
    cups={'cup':1,'tbsp':16,'tsp':48,'fl oz':8}
    cup=grams[plain[0]]*cups[plain[0]] if plain else 0
    measured=[u for u in grams if re.match(r'(cup|tbsp|tsp), ',u) and abs(grams[u]*cups[u.split(',')[0]]-cup)>cup*.03]
    measured=sorted(measured,key=lambda u:u[0]!='c')[:3-len(plain)]
    rest=[u for u in grams if u not in VOLUMES.values() and not re.match(r'(cup|tbsp|tsp), ',u) and u!='serving']
    sizes=sorted((u for u in rest if u in SIZES),key=SIZES.index)
    if len(sizes)>3: sizes=[u for u in sizes if u in ('small','medium','large')]
    pieces=[u for u in rest if u not in SIZES][:5-len(sizes)]
    units=plain+measured+sizes+pieces+[u for u in ('serving',) if u in grams]
    return ';'.join((u+' '+NAMED[key] if u in SIZES and key in NAMED else u)+'='+number(grams[u]) for u in units)
# MiraFit has named the sizes of these two since its first version.
NAMED={'171688':'apple','173944':'banana'}
portions=defaultdict(list)
for row in source('food_portion'):
    portions[row['fdc_id']].append((row['modifier'],float(row['amount'] or 0),float(row['gram_weight'] or 0)))
out=[]
for food in source('food'):
    key=food['fdc_id']
    values=[nut[key].get(c,'') for c in codes]
    if all(values[:4]) and all(0<=float(x)<=1000 for x in values if x):
        name=' '.join(food['description'].split())
        out.append('\t'.join([key,name,*values,units_of(portions[key],key,name)]))
assert len(out)>7000
(Path(__file__).parent/'app/src/main/assets/usda.tsv').write_text('\n'.join(out)+'\n',encoding='utf8')
print(len(out))

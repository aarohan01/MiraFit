"""Regenerate the offline subset from USDA FDC SR Legacy 04/2018 CSV download."""
import csv,io,sys,zipfile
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
out=[]
for food in source('food'):
    key=food['fdc_id']
    values=[nut[key].get(c,'') for c in codes]
    if all(values[:4]) and all(0<=float(x)<=1000 for x in values if x):
        name=' '.join(food['description'].split())
        out.append('\t'.join([key,name,*values]))
assert len(out)>7000
(Path(__file__).parent/'app/src/main/assets/usda.tsv').write_text('\n'.join(out)+'\n',encoding='utf8')
print(len(out))

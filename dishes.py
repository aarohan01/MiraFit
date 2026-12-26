"""Regenerate the offline Indian dishes from two public food tables.

python3 dishes.py FoodData_Central_survey_food_json_2024-10-31.zip McCance_Widdowsons_..._Dataset_2021.xlsx

- USDA FNDDS 2021-2023, https://fdc.nal.usda.gov/download-datasets, public domain (CC0 1.0)
- UK CoFID 2021, McCance and Widdowson's The Composition of Foods Integrated Dataset, Crown copyright, Open Government
  Licence v3.0, https://www.gov.uk/government/publications/composition-of-foods-integrated-dataset-cofid

Every number comes from the tables. Only the choice of dishes, their short names, and the words that also find them are
written here. The UK table counts carbohydrate without fiber, and MiraFit counts it with fiber, as the USDA does, so the
fiber listed for the same dish is added. A trace counts as 0. A dish without one of the main values is left out, and
fiber that isn't listed stays unknown.

Needs openpyxl.
"""
import json,sys,zipfile
from pathlib import Path
import openpyxl

# FDC food code | name | details | other words | portions: a unit in MiraFit = the portion in the table
USDA='''
41305050|Dal||lentils peas daal dahl|cup=1 cup
41311030|Lentil Curry||dal masoor|cup=1 cup
41311040|Lentil Curry with Rice||dal chawal bhat|cup=1 cup
58160805|Rice with Lentils|Fat Added|khichdi khichadi dal chawal|cup=1 cup
58160810|Rice with Lentils|No Added Fat|khichdi khichadi dal chawal|cup=1 cup
41311020|Sambar|Lentil and Vegetable Stew|sambhar kuzhambu|cup=1 cup
41311000|Papad|Grilled|papadum pappadam poppadom|papad=1 papad
51300175|Roti|Chapati|phulka chapatti indian bread|medium roti=1 medium chappatti or roti (7");small roti=1 small chappatti or roti (6");large roti=1 large chappatti or roti (8")
51300185|Paratha||parantha parotta indian bread|paratha=1 paratha
51300180|Puri|Fried Bread|poori indian bread|puri=1 puri (approx 4-4/5" dia)
51108100|Naan||nan indian bread|naan=1 Naan (10" dia);quarter naan=1 piece (1/4 of 10" dia)
55702000|Idli|Steamed Rice Cake|idly|idli=1 item
55702100|Dosa|Plain|dosai crepe|medium dosa=1 medium;small dosa=1 small;large dosa=1 large
58174100|Masala Dosa|With Filling|dosai crepe|medium dosa=1 medium;small dosa=1 small;large dosa=1 large
58175000|Vada|Lentil or Bean Fritter|vadai wada medu|vada=1 item, any size
58174000|Upma||uppittu rava semolina sooji|cup=1 cup, cooked
58124500|Samosa|Potatoes and Peas|aloo|large samosa=1 regular/large;small samosa=1 small/individual
75440400|Pakora|Vegetable|bhajiya bhaji pakoda|pakora=1 pakora
72125310|Palak Paneer||saag spinach cheese|cup=1 cup
72125500|Chana Saag|Spinach and Chickpeas|channa chole palak|cup=1 cup
75440600|Vegetable Curry||sabzi subji|cup=1 cup
75440610|Vegetable Curry with Rice||sabzi subji|cup=1 cup
27146150|Chicken Curry||murgh|cup=1 cup
27146155|Chicken Curry with Rice||murgh|cup=1 cup
27116100|Meat Curry|Beef, Lamb, Mutton, Goat or Pork|gosht|cup=1 cup
27116110|Meat Curry with Rice|Beef, Lamb, Mutton, Goat or Pork|gosht|cup=1 cup
27150320|Fish Curry|Or Shrimp|machli meen prawn|cup=1 cup
27150325|Fish Curry with Rice|Or Shrimp|machli meen prawn|cup=1 cup
27243100|Chicken Biryani||biriyani murgh|cup=1 cup
27213010|Meat Biryani|Beef, Lamb, Mutton, Goat or Pork|biriyani gosht|cup=1 cup
58160000|Vegetable Biryani||biriyani pulao pulav|cup=1 cup
14110050|Paneer||cheese|cup=1 cup
81204000|Ghee|Clarified Butter|ghi|tbsp=1 tablespoon
63409020|Chutney|Fruit|chatni tamarind imli|tbsp=1 tablespoon
92306800|Chai|Tea with Milk, Hot|masala latte|cup=1 cup
13210450|Firni|Rice Pudding|phirni kheer|cup=1 cup
13252500|Barfi|Milk Sweet|burfi mithai|barfi=1 piece
91718300|Ladoo||laddu laddoo mithai|ladoo=1 piece
'''

# CoFID food code | name | details | other words
UK='''
13-484|Mixed Dal|Homemade|dahl lentils tadka
12-468|Urad Dal|Black Lentil Curry, Homemade|dahl
12-467|Sambar|Homemade|sambhar lentils
15-762|Masoor Dal|Red Lentils, Punjabi, Homemade|dahl lentil curry
15-758|Masoor Dal with Tomato|Red Lentils, Punjabi, Homemade|dahl lentil curry
15-763|Masoor Dal|Red Lentils, Bangladeshi, with Butter, Homemade|dahl lentil curry
15-764|Masoor Dal|Red Lentils, Bangladeshi, with Vegetable Oil, Homemade|dahl lentil curry
15-759|Masoor Dal with Tomato|Red Lentils, Thin, with Butter, Homemade|dahl lentil curry
15-760|Masoor Dal with Tomato|Red Lentils, Thin, with Vegetable Oil, Homemade|dahl lentil curry
15-765|Whole Masoor Curry|Lentils, Gujarati, Homemade|dal
15-766|Whole Masoor Curry|Lentils, Punjabi, Homemade|dal
15-757|Masoor and Moong Dal|Homemade|mung lentil curry
15-125|Masoor and Moong Dal with Tomato|Punjabi, Homemade|mung lentil curry
15-768|Moong Dal|Bengali, Thin, Homemade|mung curry
15-132|Moong Dal with Tomato|Punjabi, Homemade|mung curry
15-767|Moong Dal with Spinach|Gujarati, Homemade|mung curry palak
15-771|Whole Moong Curry|Gujarati, Homemade|mung sabut dal
15-490|Whole Moong Curry|Punjabi, Homemade|mung sabut dal
15-777|Toor Dal with Tomato|Pigeon Peas, Thin, Homemade|arhar tur curry
15-778|Toor Dal with Tomato and Peanuts|Pigeon Peas, Gujarati, Homemade|arhar tur curry
15-779|Toor Dal|Pigeon Peas, with Butter, Homemade|arhar tur curry
15-780|Toor Dal|Pigeon Peas, with Vegetable Oil, Homemade|arhar tur curry
15-641|Chana Dal|Punjabi, Homemade|chickpea curry
15-742|Chana Dal with Spinach|With Butter, Homemade|chickpea curry palak
15-743|Chana Dal with Spinach|With Vegetable Oil, Homemade|chickpea curry palak
15-736|Whole Urad Curry|Black Gram, Bengali, Thin, Homemade|dal sabut
15-737|Whole Urad Curry|Black Gram, Gujarati, Homemade|dal sabut
15-735|Urad and Kidney Bean Curry|Homemade|dal makhani rajma
15-511|Dal Dhokli|Gujarati, Homemade|dhokari toor
13-099|Moong Dal|Boiled in Water|mung split
13-105|Toor Dal|Pigeon Peas, Boiled in Water|arhar tur split
13-061|Urad Dal|White, Boiled in Water|black gram split
13-059|Urad Dal|With Skin, Boiled in Water|black gram split chilka
15-744|Chickpea Curry|Gujarati, Homemade|chole chana chhole
15-746|Chickpea and Tomato Curry|Gujarati, with Ghee, Homemade|chole chana chhole
15-747|Chickpea and Tomato Curry|Gujarati, with Vegetable Oil, Homemade|chole chana chhole
15-107|Chickpea and Tomato Curry|Punjabi, with Butter, Homemade|chole chana chhole
15-108|Chickpea and Tomato Curry|Punjabi, with Vegetable Oil, Homemade|chole chana chhole
15-745|Chickpea and Potato Curry|Gujarati, with Yogurt, Homemade|chole chana aloo
15-785|Kidney Bean Curry|Gujarati, Homemade|rajma
15-146|Kidney Bean Curry|Punjabi, Homemade|rajma
15-784|Kidney Bean and Moong Curry|Homemade|rajma mung
15-738|Black-Eyed Bean Curry|Gujarati, Homemade|lobia chawli rongi pea
15-095|Black-Eyed Bean Curry|Punjabi, Homemade|lobia chawli rongi pea
15-809|Kadhi|Yogurt with Chickpea Flour, Gujarati, Homemade|khadhi curd besan
15-528|Khichdi|Moong Dal and Rice, with Ghee|khichadi khichri
15-529|Khichdi|Moong Dal and Rice, with Vegetable Oil|khichadi khichri
15-820|Lentil Cutlets|Gujarati, Fried, Homemade|masoor tikki
15-741|Cauliflower and Potato Curry|Gujarati, Homemade|aloo gobi sabzi
15-679|Cauliflower and Potato Bhaji|Bangladeshi, Homemade|aloo gobi sabzi
15-678|Cauliflower Bhaji|Homemade|gobi sabzi
15-680|Cauliflower and Vegetable Bhaji|Homemade|gobi sabzi
15-021|Cauliflower, Potato and Pea Bhaji|Punjabi, with Butter|aloo gobi matar sabzi
15-022|Cauliflower, Potato and Pea Bhaji|Punjabi, with Vegetable Oil|aloo gobi matar sabzi
15-739|Bombay Potato|Homemade|aloo curry
15-782|Potato Curry|Gujarati, Homemade|aloo batata sabzi
15-783|Potato Curry|Punjabi, Homemade|aloo sabzi
15-692|Potato Bhaji|With Ghee, Homemade|aloo batata sabzi
15-693|Potato Bhaji|With Vegetable Oil, Homemade|aloo batata sabzi
15-690|Potato and Onion Bhaji|Bangladeshi, Homemade|aloo sabzi
15-689|Potato and Green Pepper Bhaji|Punjabi, Homemade|aloo shimla mirch capsicum sabzi
15-691|Potato, Onion and Mushroom Bhaji|Homemade|aloo sabzi
15-776|Pea and Potato Curry|Canned Peas, Homemade|aloo matar sabzi
15-781|Potato and Pea Curry|Bangladeshi, Homemade|aloo matar sabzi
15-628|Aloo Methi|Potato and Fenugreek, Homemade|sabzi
15-688|Potato and Fenugreek Bhaji|Gujarati, Homemade|aloo methi sabzi
15-695|Spinach and Potato Bhaji|Homemade|aloo palak saag
15-787|Spinach and Potato Curry|Masala, Homemade|aloo palak saag
15-040|Potato, Spinach and Cauliflower Bhaji|Homemade|aloo palak gobi
15-694|Spinach Bhaji|Homemade|palak saag sabzi
15-629|Saag|Spinach Curry, Homemade|palak
15-682|Mustard Leaf Bhaji|Homemade|sarson ka saag
15-683|Mustard Leaf and Spinach Bhaji|Homemade|sarson ka saag palak
15-627|Bhindi Sabzi|Okra Curry, Homemade|subji
15-684|Okra Bhaji|Bangladeshi, with Ghee, Homemade|bhindi sabzi
15-685|Okra Bhaji|Bangladeshi, with Vegetable Oil, Homemade|bhindi sabzi
15-686|Okra Bhaji|Dry, Homemade|bhindi sabzi
15-669|Eggplant and Potato Bhaji|Homemade|aloo baingan aubergine brinjal
15-670|Eggplant, Pea, Potato and Cauliflower Bhaji|Gujarati, Homemade|baingan aubergine brinjal gobi
15-001|Stuffed Eggplant|Lentils and Vegetables|bharwa baingan aubergine brinjal
15-671|Cabbage Bhaji|Homemade|patta gobi sabzi
15-740|Cabbage Curry|Masala, Homemade|patta gobi sabzi
15-672|Cabbage and Pea Bhaji|Bangladeshi, with Ghee, Homemade|patta gobi matar
15-673|Cabbage and Pea Bhaji|Bangladeshi, with Rapeseed Oil, Homemade|patta gobi matar
15-674|Cabbage and Potato Bhaji|Punjabi, with Butter, Homemade|aloo patta gobi
15-675|Cabbage and Potato Bhaji|Punjabi, with Vegetable Oil|aloo patta gobi
15-016|Cabbage and Spinach Bhaji|Punjabi|patta gobi palak
15-676|Carrot, Potato and Pea Bhaji|Punjabi, with Butter, Homemade|aloo gajar matar
15-677|Carrot, Potato and Pea Bhaji|Punjabi, with Vegetable Oil, Homemade|aloo gajar matar
15-024|Green Bean Bhaji|Punjabi|sabzi
15-755|Green Bean Curry|Masala, Gujarati, Homemade|sabzi
15-687|Pea Bhaji|Pakistani, Homemade|matar sabzi
15-681|Mushroom Bhaji|Homemade|khumb sabzi
15-025|Bitter Gourd Bhaji|With Ghee, Homemade|karela
15-026|Bitter Gourd Bhaji|With Vegetable Oil, Homemade|karela
15-756|Bitter Gourd Curry|Punjabi, Homemade|karela
15-774|Bottle Gourd Kofta Curry|Gujarati, Homemade|dudhi lauki
15-788|Tinda and Potato Curry|Punjabi, Homemade|aloo gourd
15-749|Zucchini and Potato Curry|Punjabi, Homemade|courgette aloo
15-696|Turnip Bhaji|Homemade|shalgam
15-697|Turnip and Onion Bhaji|Punjabi, Homemade|shalgam
15-047|Mixed Vegetable Bhaji|Punjabi, with Butter|sabzi
15-048|Mixed Vegetable Bhaji|Punjabi, with Vegetable Oil|sabzi
15-698|Mixed Vegetable Bhaji|With Butter, Homemade|sabzi
15-699|Mixed Vegetable Bhaji|With Rapeseed Oil, Homemade|sabzi
15-789|Vegetable Curry|Frozen Vegetables, Homemade|sabzi
15-791|Vegetable Curry|Homemade|sabzi
15-792|Vegetable Curry|Pakistani, with Coconut, Homemade|sabzi
15-619|Vegetable Curry|Ready Meal, without Rice|korma jalfrezi
15-731|Almond Curry|Homemade|badam
15-750|Egg and Potato Curry|Homemade|anda aloo
15-753|Egg Curry|Punjabi, with Butter, Homemade|anda
15-754|Egg Curry|Punjabi, with Rapeseed Oil, Homemade|anda
12-956|Masala Omelet|Homemade|omelette anda egg curried
19-322|Chicken Curry|Takeout, Average of Five Kinds|korma tikka masala jalfrezi dhansak dopiaza murgh takeaway
19-520|Chicken Curry|Ready Meal|murgh korma masala
19-296|Chicken Tikka Masala|Ready Meal|butter murgh makhani
19-565|Chicken Korma|Homemade|murgh curry
19-567|Chicken Vindaloo|Homemade|murgh curry
19-568|Chicken Vindaloo|Reduced Fat, Homemade|murgh curry
19-449|Chicken Balti|Ready Meal|murgh curry
19-540|Tandoori Chicken|Ready Meal|murgh tikka
19-454|Chicken Biryani|Takeout|biriyani murgh takeaway
19-591|Lamb Biryani|Homemade|biriyani mutton gosht
19-592|Lamb Biryani|Reduced Fat, Homemade|biriyani mutton gosht
19-595|Lamb Rogan Josh|Homemade|mutton gosht curry
19-599|Lamb Vindaloo|Homemade|mutton gosht curry
19-480|Lamb Keema|Homemade|kheema mince mutton
19-593|Lamb Keema|Reduced Fat, Homemade|kheema mince mutton
19-594|Lamb Kofta|Coated with Breadcrumbs, Homemade|mutton
19-549|Beef Curry|Homemade|
19-472|Beef Curry|Reduced Fat, Homemade|
19-547|Beef and Spinach Curry|Homemade|palak saag
19-587|Beef Keema|Homemade|kheema mince
19-642|Beef Kofta|Homemade|
16-364|Fish Curry|White Fish, Homemade|machli
16-446|Fish Curry|Bangladeshi, Homemade|machher jhol rohu machli
16-462|Fish and Vegetable Curry|Bangladeshi, Homemade|hilsa rohu machli
16-455|Haddock Curry|Bengali, Homemade|fish machli
16-456|Herring Curry|Bengali, Homemade|fish machli
16-365|Shrimp Bhuna|Takeout|prawn jhinga curry takeaway
16-366|Shrimp Madras|Takeout|prawn jhinga curry takeaway
16-457|Shrimp and Mushroom Curry|Homemade|prawn jhinga
11-968|Pulao|Plain Rice, Homemade|pilau pilaf pulav
12-472|Vegetable Pulao|Homemade|pilau pilaf pulav rice
15-846|Mushroom Pulao|Homemade|pilau pilaf rice
16-461|Shrimp Pulao|Homemade|pilau pilaf prawn rice
11-987|Chapati|Made with Fat|roti chapatti bread
11-459|Chapati|Made without Fat|roti phulka chapatti bread
11-1104|Paratha|Homemade|parantha bread
11-912|Mooli Paratha|Radish Filling, Homemade|parantha bread
11-911|Puri|Homemade|poori fried bread
11-973|Naan|Store-Bought|nan bread
11-910|Peshwari Naan|Nuts and Raisins|nan bread
11-998|Papad|Fried, Takeout|papadum poppadom takeaway
15-513|Dosa Filling|Vegetable, Homemade|masala aloo
19-326|Meat Samosa|Takeout|keema takeaway
15-305|Vegetable Samosa|Store-Bought|aloo
19-596|Lamb Samosa|Baked, Homemade|keema mutton
19-597|Lamb Samosa|Deep Fried, Homemade|keema mutton
11-1101|Pakora|Homemade|bhajiya pakoda
15-620|Vegetable Pakora|Takeout|bhajiya pakoda takeaway
15-828|Onion Pakora|Fried, Homemade|bhajiya bhaji kanda pakoda
15-831|Potato Pakora|Fried, Homemade|bhajiya aloo batata pakoda
15-826|Eggplant Pakora|Fried, Homemade|bhajiya baingan aubergine pakoda
15-827|Cauliflower Pakora|Fried, Homemade|bhajiya gobi pakoda
15-832|Spinach Pakora|Fried, Homemade|bhajiya palak pakoda
15-829|Potato and Cauliflower Pakora|Fried, Homemade|bhajiya aloo gobi pakoda
15-830|Potato, Carrot and Pea Pakora|Fried, Homemade|bhajiya aloo pakoda
17-764|Bombay Mix|Snack|chivda namkeen farsan
17-782|Chivda|Snack, Homemade|chevda chevra chewra namkeen
17-836|Sev|Snack, Homemade|ganthia gathiya namkeen besan
12-495|Paneer|Store-Bought, UK|cheese
12-595|Raita|With Chickpea Flour, Homemade|dahi curd besan
17-832|Raita|Homemade|dahi curd yogurt
12-373|Lassi|Sweetened|dahi curd drink
17-640|Ghee|From Butter|ghi
17-343|Mango Chutney|Sweet|aam chatni
12-606|Kulfi|Ice Cream, Homemade|
11-1081|Gulab Jamun|Homemade|jamen jambu mithai
11-1083|Gulab Jamun|Store-Bought|jamen jambu mithai
17-798|Carrot Halwa|Homemade|gajar halva mithai
17-799|Semolina Halwa|Homemade|sooji suji rava halva sheera mithai
'''

def lines(text): return [line.split('|') for line in text.strip().split('\n')]
def number(x): return format(round(float(x),4),'g')
out,seen=[],set()
def add(key,name,details,words,values,portions,energy):
    kcal,protein,carbs,fat,fiber=values
    assert all(float(v)>=0 for v in values if v) and float(protein)+float(carbs)+float(fat)<=101,name
    # Both tables work the calories out of the other values, so a slip in reading them would show here.
    assert abs(energy-float(kcal))<=max(12,.12*float(kcal)),(name,kcal,energy)
    # Written as the app writes a title: a capital for every word of the name and for every detail.
    name=' '.join(w[0].upper()+w[1:] for w in name.split())
    details=', '.join(d[0].upper()+d[1:] for d in details.split(', ') if d)
    title=name+'.'+(f' • {details}.' if details else '')
    assert title not in seen and key not in seen,title
    seen.update((key,title))
    out.append('\t'.join([key,title,*values,portions,words]))

archive=zipfile.ZipFile(sys.argv[1])
survey={str(f['foodCode']):f for f in json.load(archive.open(archive.namelist()[0]))['SurveyFoods']}
for code,name,details,words,portions in lines(USDA):
    food=survey[code]
    listed={n['nutrient']['number']:n for n in food['foodNutrients']}
    assert [listed[n]['nutrient']['unitName'] for n in ('208','203','205','204','291')]==['kcal','g','g','g','g']
    values=[number(listed[n]['amount']) for n in ('208','203','205','204','291')]
    grams={p['portionDescription']:p['gramWeight'] for p in food['foodPortions']}
    units=';'.join(unit+'='+number(grams[portion]) for unit,portion in (p.split('=',1) for p in portions.split(';')))
    p,c,f=(float(v) for v in values[1:4])
    add('fdc_'+str(food['fdcId']),name,details,words,values,units,4*p+4*c+9*f)

sheet=openpyxl.load_workbook(sys.argv[2],read_only=True)['1.3 Proximates']
rows=sheet.iter_rows(values_only=True)
head={h:i for i,h in enumerate(next(rows)) if h}
table={r[0]:r for r in rows if r[0]}
def cell(row,column):
    """A value of the table, 0 for a trace, and None when it isn't listed."""
    v=row[head[column]]
    v='' if v is None else str(v).strip()
    return 0.0 if v=='Tr' else None if v in ('','N') else float(v)
for code,name,details,words in lines(UK):
    row=table[code]
    protein,fat,carbs,kcal=(cell(row,c) for c in ('Protein (g)','Fat (g)','Carbohydrate (g)','Energy (kcal) (kcal)'))
    assert None not in (protein,fat,carbs,kcal),(code,row[1])
    # Fiber as labels count it, or else as the older method does.
    fiber=cell(row,'AOAC fibre (g)')
    if fiber is None: fiber=cell(row,'NSP (g)')
    values=[number(kcal),number(protein),number(carbs+(fiber or 0)),number(fat),'' if fiber is None else number(fiber)]
    add('cofid_'+code,name,details,words,values,'',4*protein+3.75*carbs+9*fat)

(Path(__file__).parent/'app/src/main/assets/dishes.tsv').write_text('\n'.join(out)+'\n',encoding='utf8')
print(len(out))

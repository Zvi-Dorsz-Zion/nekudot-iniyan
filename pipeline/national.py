"""National edition. Run from the source root. Only writes to a new output directory."""
import argparse, collections, hashlib, json, math, re, sqlite3
from pathlib import Path
import build_db as B
from build_db import C, H, TH, dist_m, cell

stats = collections.Counter()
cities, labels = {}, {}
anchors = collections.defaultdict(dict)
legacy = set(C.BY_NAME)
idx = B.AddressIndex()
addr_grid = collections.defaultdict(list)

def norm(s):
    return C.norm_label(s).replace(' ','').replace('תקווה','תקוה')

def centre(xy):
    # Approximate inverse ITM, used only to reject implausible city labels, never for a POI.
    x,y = divmod(int(xy), 1000000)
    dx,dy = x-219529.584, y-626907.39
    lat = 31.734394 + dy/110900
    lat -= math.degrees(math.tan(math.radians(lat))*(dx/6378137)**2/2)
    return lat, 35.204517 + dx/(111320*math.cos(math.radians(lat)))

def load_cities(path):
    groups={1:'ירושלים והסביבה',2:'צפון',3:'חיפה',4:'מרכז',5:'תל אביב',6:'דרום',7:'יהודה ושומרון'}
    for a in json.loads(path.read_text(encoding='utf-8-sig'))['result']['records']:
        pos=a['קואורדינטות']
        if not pos or 'מ"א' in a['שם יישוב'] or 'של"ש' in a['שם יישוב']: continue
        name=re.sub(r'\s*-\s*','-',a['שם יישוב'].strip('* '))
        name={'הרצלייה':'הרצליה','נהרייה':'נהריה','פרדסייה':'פרדסיה','דבורייה':'דבוריה'}.get(name,name)
        old=C.lookup(name)
        if old: name=old['name']
        pop=int(a['סך הכל אוכלוסייה 2023 - ארעי'] or 0)
        rad=13000 if pop>180000 else 9500 if pop>70000 else 6500 if pop>20000 else 4000 if pop>5000 else 2400
        if old: rad=old['rmax_m']
        cities[name]=(*centre(pos),rad)
        C.BY_NAME.setdefault(name,{'tier':3})
        B.REGION.setdefault(name,groups.get(a['סמל מחוז'],a['שם מחוז']))
        for alias in (name,a['שם יישוב'],name.replace('ייה','יה'),a['שם יישוב באנגלית'],a['תעתיק']):
            if alias: labels[norm(alias)]=name
    for c in C.CITIES:
        cities[c['name']]=(c['lat'],c['lng'],c['rmax_m'])
        for alias in c['aliases']: labels[norm(alias)]=c['name']
    for name,aliases in {
        'מעלה אדומים':'maale adumim|maale adummim','כוכב יאיר':'כוכב יאיר צור יגאל|צור יגאל',
        'תל אביב-יפו':'תל אביב|יפו|tel aviv|tel aviv yafo|tel aviv jaffa|jaffa|yafo|tel aviv tel aviv yafo',
        'מודיעין-מכבים-רעות':'מודיעין|מודיעין מכבים רעות|modiin|modiin maccabim reut',
        'באר שבע':'beer sheva|beersheba|beer sheba','חיפה':'haifa|hefa',
        'ראשון לציון':'rishon lezion|rishon letsiyon|rishon le zion|ראשלצ',
        'פרדס חנה-כרכור':'פרדס חנה|כרכור|pardes hanna karkur',
        'יהוד-מונוסון':'יהוד|yehud','רמת גן':'ramat gan','הרצליה':'herzlia|herzliya',
        'חולון':'holon','עכו':'acre|akko','בת ים':'bat yam','אילת':'eilat',
        'רעננה':'raanana','גבעתיים':'givatayim','רחובות':'rehovot',
        'כפר סבא':'kfar saba','נוף הגליל':'נצרת עילית|nof hagalil','הוד השרון':'hod hasharon',
        'חדרה':'hadera','ראש העין':'rosh haayin','קיסריה':'caesarea'
    }.items():
        if name in cities:
            for alias in aliases.split('|'): labels[norm(alias)]=name

def direct(label,x,y):
    city=labels.get(norm(label))
    if city:
        a,b,r=cities[city]
        if dist_m(x,y,a,b)<=r and not (city=='ירושלים' and not 31.715<=x<=31.875):
            return city

def infer(x,y):
    cx,cy=cell(x,y)
    votes=[]
    for i in range(cx-1,cx+2):
        for j in range(cy-1,cy+2):
            for (a,b),city in anchors.get((i,j),{}).items():
                d=dist_m(x,y,a,b)
                if d<125: votes.append((d,city))
    nearest=sorted(votes)[:12]
    if len(nearest)>=3:
        city,n=collections.Counter(v for _,v in nearest).most_common(1)[0]
        if n>=len(nearest)*.8: return city

def key(s):
    return H.normalize(s or '').replace(' ','').replace('בעמ','')

def uid(s):
    return hashlib.sha256(s.encode()).hexdigest()[:12]

def db(path):
    c=sqlite3.connect(path.resolve().as_uri()+'?mode=ro&immutable=1',uri=True)
    c.row_factory=sqlite3.Row
    return c

def originals(path):
    c=db(path)
    phones=collections.defaultdict(list)
    for p in c.execute('select * from phone order by poi_id,ord'):
        phones[p['poi_id']].append((p['disp'],p['num'],p['kind']))
    seen={}
    for p in c.execute('select p.*,c.name as city,k.name as cat from poi p join city c on c.id=p.city_id join category k on k.id=p.cat_id order by p.id'):
        r=dict(p)
        combo=(r['name'],r['city'],r['addr'],r['phone1'])
        r.update(src_id=f"{r['uid']:012x}",phones=phones[r['id']],sources=r['src'].split(' · '),
                 sc=len(r['src'].split(' · ')),inferred=bool(r['flags']&1),conf=.8,origin='base')
        if r['addr'] and r['phone1'] and combo in seen:
            first=seen[combo]
            for field in ['alt','web','hours','sub']:
                first[field]=first[field] or r[field]
            for ph in r['phones']:
                if ph not in first['phones']: first['phones'].append(ph)
            first['sources']=list(dict.fromkeys(first['sources']+r['sources']))
            stats['merged_original']+=1
        else: seen[combo if r['addr'] and r['phone1'] else r['uid']]=r
    return list(seen.values())

def source_rows(data,include_mapsi):
    if include_mapsi:
        c=db(data/'mapsi.db')
        for p in c.execute('select id,name_primary,name_he,name_en,category,lat,lng,address,city,phone,website,hours,sources,source_count,confidence from business order by rowid'):
            yield 'mapsi',dict(p)
    c=db(data/'israel_directory.db')
    for p in c.execute('select * from places order by id'):
        street=' '.join(str(s).strip() for s in (p['street'],p['house_number']) if s)
        src=(p['source'] or 'PocketIL').replace('+',',')
        yield 'pocket',dict(id=uid(f"PocketIL|{p['name']}|{p['lat']:.6f}|{p['lon']:.6f}"),name_primary=p['name'],
            name_he=None,name_en=None,category=p['category'],lat=p['lat'],lng=p['lon'],address=street,city=p['city'],
            phone=';'.join(filter(None,[p['phone'],p['phone_secondary']])),website=None,hours=p['opening_hours'],
            sources=src,source_count=len(src.split(',')),confidence=.7)

def make(name,category,city,address,phone,x,y,source,code):
    return dict(id=uid(source+code),name_primary=name,name_he=None,name_en=None,category=category,lat=x,lng=y,
                address=address,city=city,phone=phone,website=None,hours=None,sources=source,source_count=1,confidence=.95)

def official(data):
    for p in json.loads((data/'banks.json').read_text(encoding='utf8'))['result']['records']:
        if p['Branch_Type']!='רגיל' or p['Close_Date'] or not p['X_Coordinate'] or not p['Y_Coordinate']:continue
        x,y=float(p['X_Coordinate']),float(p['Y_Coordinate'])
        name=p['Bank_Name'].replace('בע"מ','').strip()+' – סניף '+p['Branch_Name'].strip()
        yield 'bank',make(name,'bank',p['City'],p['Branch_Address'],p['Telephone'],x,y,'בנק ישראל',str(p['Bank_Code'])+'/'+str(p['Branch_Code']))
    seen=set()
    for p in json.loads((data/'mot.json').read_text(encoding='utf8'))['result']['records']:
        code=str(p['mispar_mosah'])
        if code in seen: continue
        seen.add(code)
        a=p['ktovet'] or ''
        if not re.search(r'\d',a):continue
        city=labels.get(norm(p['yishuv']))
        locations=addr_grid.get((city,key(a)))
        if not locations:continue
        x,y=locations[0]
        if any(dist_m(x,y,*other)>65 for other in locations):continue
        yield 'garage',make(p['shem_mosah'],'automotive_repair',city,a,p['telephone'],x,y,'משרד התחבורה',code)

    for p in json.loads((data/'fuel.json').read_text(encoding='utf8'))['result']['records']:
        x,y=p['נ.צ. רוחב'],p['נ.צ. אורך']
        if not x or not y:continue
        yield 'fuel',make((p['חברה'] or '')+' – '+(p['שם_תחנה'] or ''),'fuel',p['רשות_מקומית'],p['כתובת'],None,float(x),float(y),'משרד האנרגיה',str(p['מס_מינהל_הדלק']))

class Directory:
    def __init__(self):
        self.grid=collections.defaultdict(list)
        self.names=collections.defaultdict(list)
        self.phones=collections.defaultdict(list)
        self.records=[]
        self.ids=set()
        self.addresses={}
        self.match=None                     # the existing record that made add() refuse the last one

    def add(self,r):
        B._prep(r)
        self.match=None
        city=r['city']
        x,y=r['lat'],r['lng']
        k=key(r['name'])
        a=key(r['addr'])
        phones=[ph[1] for ph in r['phones'] if ph[2] in (1,2,3)]
        cx,cy=cell(x,y)
        if r['origin']!='base':
            if not k or r['src_id'][:12] in self.ids: return 'uid'
            if a and (city,k,a) in self.addresses:
                self.match=self.addresses[city,k,a]
                return 'address'
            for phone in phones:
                for o in self.phones.get(phone,()):
                    self.match=o
                    d=dist_m(x,y,o['lat'],o['lng'])
                    if d<160 and (k==o['k'] or not a or not o['addr'] or B.name_sim(r,o)>=.34):return 'phone'
                    if city==o['city'] and (k==o['k'] or B.name_sim(r,o)>=.55) and (d<550 or not a or not o['addr']):
                        return 'phone'
            for o in self.names.get((city,k),()):
                if dist_m(x,y,o['lat'],o['lng'])<300:
                    self.match=o
                    return 'name'
            for i in range(cx-1,cx+2):
                for j in range(cy-1,cy+2):
                    for o in self.grid.get((i,j),()):
                        d=dist_m(x,y,o['lat'],o['lng'])
                        if d>125:continue
                        self.match=o
                        if k==o['k'] or k==o.get('altkey') or (r['alt'] and key(r['alt'])==o['k']):return 'near_name'
                        if r['origin'] in ('bank','garage','fuel') and o['cat']==r['cat']:return 'near_official'
                        if d<95 and B.name_sim(r,o)>=.58:return 'similar'
                        if d<60 and min(len(k),len(o['k']))>=4 and (k in o['k'] or o['k'] in k):return 'contained'
                        if o['cat']==r['cat'] and (d<12 or (a and a==o['addrkey'])) and H.has_hebrew(r['name'])!=H.has_hebrew(o['name']):return 'translation'
        self.match=None
        r.update(k=k,addrkey=a,altkey=key(r['alt']))
        self.ids.add(r['src_id'][:12])
        self.grid[cx,cy].append(r)
        self.names[city,k].append(r)
        if a:
            self.addresses.setdefault((city,k,a),r)
            if any(t.isdigit() for t in a): addr_grid[city,a].append((x,y))
        for phone in phones:self.phones[phone].append(r)
        self.records.append(r)
        stats['added_'+r['origin']]+=1

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('--base',type=Path,required=True)
    ap.add_argument('--data',type=Path,required=True)
    ap.add_argument('--out',type=Path,required=True)
    ap.add_argument('--mapsi',action='store_true')
    args=ap.parse_args()
    data=args.data
    expected={'israel_directory.db':'826bf75390ce6310cbb14cdd259f50cfa2b25ccc96deb7abadb9ae44b2218b8f'}
    if args.mapsi:expected['mapsi.db']='7f6de41f302ec111a70096d8de732cd3bfc8d0fa6af65ef31fe262ba9753d4b5'
    for fn,sha in expected.items():
        if hashlib.sha256((data/fn).read_bytes()).hexdigest()!=sha:raise ValueError(fn)
    load_cities(data/'cbs.json')
    C.BASE_IDS = dict(db(args.base).execute('select name,id from city'))
    directory=Directory()
    for r in originals(args.base):
        directory.add(r)
        if not r['inferred']:anchors[cell(r['lat'],r['lng'])][r['lat'],r['lng']]=r['city']
    print('base',len(directory.records),flush=True)
    if args.mapsi:
        for hn,street,x,y in db(data/'mapsi.db').execute('select housenumber,street,lat,lng from address'):
            idx.add(hn,street,x,y)
    for source,row in source_rows(data,args.mapsi):
        x,y=row['lat'],row['lng']
        city=direct(row['city'],x,y)
        if city: anchors[cell(x,y)][x,y]=city
    print('anchors',len(anchors),flush=True)
    def process(source,row):
        stats['examined_'+source]+=1
        x,y=row['lat'],row['lng']
        city=direct(row['city'],x,y)
        inferred=not city
        if not city and not (row['city'] or '').strip():city=infer(x,y)
        if not city:
            stats['skipped_location_'+source]+=1
            return
        if source=='mapsi' and city in legacy:return
        if source=='pocket' and (row['phone'] or '').startswith(('+962','+970','+20','+961','+963')):return
        r=B.build_record(row,city,inferred or source=='garage',idx,stats)
        if r and r['cat']=='שונות':
            r['cat']={'casual_eatery':'מסעדות','diagnostics_imaging_or_lab_service':'מעבדות ובדיקות',
                      'place_of_learning':'חינוך והדרכה','event_or_party_service':'הפקות אירועים וצילום',
                      'corporate_or_business_office':'שירותי משרד ועסקים'}.get(row['category'],r['cat'])
        if not r or not B.validate([r],stats):return

        if source=='pocket' and 'PocketIL' not in r['sources']:r['sources'].append('PocketIL')
        r['origin']=source
        reason=directory.add(r)
        if reason: stats['duplicate_'+reason]+=1
        elif inferred: stats['inferred_'+source]+=1
    for source,row in source_rows(data,args.mapsi):process(source,row)
    for source,row in official(data):process(source,row)
    records=directory.records
    print('selected',len(records),stats,flush=True)
    assert len(records)==len(directory.ids)
    assert stats['added_pocket']>0 and len(records)>40797
    args.out.mkdir(parents=True,exist_ok=False)
    out=args.out/'poi.db'
    meta=dict(db_version='4',sources='Mapsi v1 · PocketIL 2026-12 · הלשכה המרכזית לסטטיסטיקה · בנק ישראל · משרד התחבורה · משרד האנרגיה',
              attribution='© OpenStreetMap contributors (ODbL 1.0) https://www.openstreetmap.org/copyright · Overture Maps Foundation · Foursquare OS Places (Apache 2.0) · data.gov.il · Wikidata (CC0) · AllThePlaces (CC0) · האפליקציה המקורית מאת שלמה רביב, מתמחים טופ')
    B.DB_VERSION=4
    B.write_db(records,TH.load(str(Path(__file__).with_name('thesaurus.txt'))),str(out),stats,meta)
    con=db(out)
    assert con.execute('pragma integrity_check').fetchone()[0]=='ok'
    assert con.execute('select count(distinct uid) from poi').fetchone()[0]==len(records)
    assert con.execute('select sum(cnt) from city').fetchone()[0]==len(records)
    assert con.execute('select count(*) from phone ph left join poi p on ph.poi_id=p.id where p.id is null').fetchone()[0]==0
    info=dict(con.execute('select * from meta'))
    stamp=f"4-{info['built_at']}-{len(records)}|{out.stat().st_size}"
    (args.out/'db_version.txt').write_text(stamp,encoding='utf8')
    report=dict(stats=stats,final=len(records),cities=int(info['city_count']),
        with_phone=con.execute('select count(*) from poi where phone1 is not null').fetchone()[0],
        per_city=dict(con.execute('select name,cnt from city order by cnt desc')),
        per_category=dict(con.execute('select name,cnt from category where parent_id<>0 order by cnt desc')),
        hashes={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in [args.base,*[data/f for f in expected],data/'mot.json',data/'cbs.json',data/'banks.json',data/'fuel.json']})
    (args.out/'report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(stamp,report['cities'],report['with_phone'])

if __name__=='__main__':main()

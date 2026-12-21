"""Shape-check stored Garmin raw payloads against the (effective) spec. Prints paths + counts only, NEVER values.
Usage: tools/garmin-shape-check.sh (exports from the compose Postgres, runs this, deletes the export)."""
import json,sys,re,glob,collections,os
spec=json.load(open(sys.argv[1])); S=spec['components']['schemas']
DATE=re.compile(r'^\d{4}-\d{2}-\d{2}$'); DT_OFF=re.compile(r'^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:?\d{2})$')
DT_LOCAL=re.compile(r'^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?$')
issues=collections.Counter()
LOCAL_OK = "--allow-local-datetime" in sys.argv  # D1 (spec-deviations.md): offset-less date-times are expected
def res(s):
    while True:
        if '$ref' in s: s=S[s['$ref'].split('/')[-1]]; continue
        if 'allOf' in s and len(s['allOf'])==1 and not s.get('properties'): s=s['allOf'][0]; continue
        return s
def walk(v,s,path):
    s=res(s); t=s.get('type')
    if v is None: issues[(path,'null')]+=0; return
    if t=='object' or 'properties' in s:
        if not isinstance(v,dict): issues[(path,f'expected object, got {type(v).__name__}')]+=1; return
        props=s.get('properties',{}); ap=s.get('additionalProperties')
        for k,x in v.items():
            if k in props: walk(x,props[k],path+'.'+k)
            elif isinstance(ap,dict): walk(x,ap,path+'.*')
            elif x is not None: issues[(path+'.'+k,'not in spec')]+=1
    elif t=='array':
        if not isinstance(v,list): issues[(path,f'expected array, got {type(v).__name__}')]+=1; return
        for x in v:
            if x is None: issues[(path+'[]','null element')]+=1
            else: walk(x,s.get('items',{}),path+'[]')
    elif t=='string':
        if not isinstance(v,str): issues[(path,f'expected string, got {type(v).__name__}')]+=1; return
        f=s.get('format')
        if f=='date' and not DATE.match(v): issues[(path,'date format mismatch')]+=1
        if f=='date-time' and not DT_OFF.match(v) and not (LOCAL_OK and DT_LOCAL.match(v)): issues[(path,'date-time WITHOUT offset' if DT_LOCAL.match(v) else 'date-time other format')]+=1
        if 'enum' in s and v not in s['enum']: issues[(path,'value not in enum')]+=1
    elif t in('integer','number'):
        if isinstance(v,bool) or not isinstance(v,(int,float)): issues[(path,f'expected {t}, got {type(v).__name__}')]+=1
        elif t=='integer' and isinstance(v,float) and not v.is_integer(): issues[(path,'expected integer, got fraction')]+=1
    elif t=='boolean' and not isinstance(v,bool): issues[(path,'expected boolean')]+=1
for f in sorted(glob.glob(os.path.join(sys.argv[2],'*.json'))):
    schema=os.path.basename(f).split('.')[2]; rows=json.load(open(f))
    for r in rows: walk(r,{'$ref':'#/components/schemas/'+schema},schema)
    print(f'{schema}: {len(rows)} rows')
print('--- deviations (path, kind, count) ---')
for (p,k),n in sorted(issues.items()):
    if n: print(f'{n:6d}  {k:28s} {p}')

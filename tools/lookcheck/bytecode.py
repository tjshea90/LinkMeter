#!/usr/bin/env python3
"""bytecode.py OLDCLASSES NEWCLASSES: which classes and which methods of the app are not the same instructions any more."""
import sys,os,re,subprocess,concurrent.futures as F
o,n=sys.argv[1],sys.argv[2]
env=dict(os.environ); env.pop('JAVA_TOOL_OPTIONS',None)
def names(d): return sorted(os.path.relpath(os.path.join(r,f),d) for r,_,fs in os.walk(d) for f in fs if f.endswith('.class'))
a,b=names(o),names(n)
print('gone:',sorted(set(a)-set(b))); print('new:',sorted(set(b)-set(a)))
both=[x for x in a if x in set(b)]
diff=[x for x in both if open(f'{o}/{x}','rb').read()!=open(f'{n}/{x}','rb').read()]
def dump(d,x):
    t=subprocess.run(['javap','-c','-p','-constants',f'{d}/{x}'],capture_output=True,text=True,env=env).stdout
    m={};cur=None
    for l in t.splitlines():
        if re.match(r'^  \S.*[;{]?$',l) and not re.match(r'^    ',l): cur=l.strip(); m[cur]=[]
        elif cur and l.strip():
            l=re.sub(r'#\d+(, *\d+)?','#',l); l=re.sub(r'^\s*\d+: ','',l); l=re.sub(r'(goto|if\w*|tableswitch|lookupswitch)\s+\d+',r'\1',l); l=re.sub(r'\b\d+\s+\d+\s+\d+\s+(Class|any)',r'\1',l); l=re.sub(r'(ldc_w|ldc2_w|ldc)\b','ldc',l); l=re.sub(r'^\s*(default|-?\d+): \d+',r'\1',l)
            m[cur].append(' '.join(l.split()))
    return m
def one(x):
    p,q=dump(o,x),dump(n,x); r=[]
    for k in sorted(set(p)|set(q)):
        if p.get(k)!=q.get(k): r.append(('~ ' if k in p and k in q else '+ ' if k in q else '- ')+k)
    return x,r
same=0
with F.ThreadPoolExecutor(4) as ex:
    for x,r in ex.map(one,diff):
        if r: print(x[:-6].replace('com/tj/linkmeter/','')); [print('    '+y[:170]) for y in r]
        else: same+=1
print(len(both),'classes in both,',len(both)-len(diff),'the same byte for byte,',same,'more with the same instructions')

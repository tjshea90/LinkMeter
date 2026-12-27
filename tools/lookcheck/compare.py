#!/usr/bin/env python3
"""compare.py OLD NEW : the view trees of every screen the preview tests draw, two versions of the app. Same things, same words, same order, same use?"""
import sys, os, re, difflib, collections
old,new=sys.argv[1],sys.argv[2]
NEWVIEWS={'HotspotDial'}
def norm(s):
    s=re.sub(r'\d{1,2}:\d\d(:\d\d)?([  ][AP]M)?','<time>',s); s=re.sub(r'[\d.]+ GB free of [\d.]+ GB','<space>',s)
    s=re.sub(r'Password: \w{12}','Password: <made up>',s); s=re.sub(r'127\.0\.0\.1:\d+','<addr>',s); s=re.sub(r'\b\d+(\.\d+)? s\b','<sec>',s); return s
def read(p):
    r=[]
    for l in open(p,encoding='utf-8'):
        a=l.rstrip('\n').split('|')
        if len(a)<7: a=(a+['']*7)[:7]
        d,cls,st,txt=a[0],a[1],a[2],a[3]; size=a[-1]; fields=a[-2]; desc='|'.join(a[4:-2])
        if cls in NEWVIEWS: continue
        cut=re.search(r' @cut=(\d+)',l); txt=re.sub(r' @cut=\d+','',txt); desc=re.sub(r' @cut=\d+','',desc); fields=re.sub(r'\btab=\w+ ','',fields) if cls=='BarButton' else fields
        if cls=='TextView' and desc==txt: desc=''  # a heading says its own words to a screen reader (it is drawn in capitals)
        if cls in('LinearLayout','FrameLayout','View') and 'click' not in st and not txt and not desc: continue
        r.append(dict(key=norm('|'.join([cls,st.strip(),txt,desc,fields])),st=st,cls=cls,size=size,cut=int(cut[1]) if cut else 0,name=(txt or desc)[:60]))
    return r
o=set(os.listdir(old)); n=set(os.listdir(new)); both=sorted(o&n)
print(len(both),'screens in both; only old:',sorted(o-n),'only new:',sorted(n-o))
diffs=collections.Counter(); where={}; small=collections.Counter(); cuts=collections.Counter(); views=0; same=0
for f in both:
    a,b=read(f'{old}/{f}'),read(f'{new}/{f}'); views+=len(a)
    ka,kb=[x['key'] for x in a],[x['key'] for x in b]
    if ka==kb: same+=1
    sm=difflib.SequenceMatcher(None,ka,kb,autojunk=False)
    for t,i1,i2,j1,j2 in sm.get_opcodes():
        if t=='equal':
            for x,y in zip(a[i1:i2],b[j1:j2]):
                if 'click' in x['st'] and '-' not in x['st'] and x['size'] and y['size']:
                    ow,oh=map(int,x['size'].split('x')); nw,nh=map(int,y['size'].split('x'))
                    if (nh<oh-1 and nh<48) or (nw<ow-1 and nw<48): small[f"{x['cls']} '{norm(x['name'])}' {x['size']} -> {y['size']}"]+=1; where.setdefault('s'+x['name'],f)
                if y['cut']>x['cut']: cuts[f"{x['cls']} '{norm(x['name'])}' cut {x['cut']} -> {y['cut']}"]+=1
        else:
            k='- '+' || '.join(ka[i1:i2])[:600]+'\n+ '+' || '.join(kb[j1:j2])[:600]; diffs[k]+=1; where.setdefault(k,f)
print(views,'views compared;',same,'screens identical in every view, word, state and order')
for t,c in(('DIFFERENT',diffs),('SMALLER TO HIT',small),('CUT MORE',cuts)):
    print('==',t,len(c))
    for k,v in c.most_common(60): print(v,'x',where.get(k,''),'\n  '+k)

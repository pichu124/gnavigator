"""Đếm ngã tư ở Hà Nội có ghi làn rẽ (thẻ turn:lanes) trong OSM. Nút cách nhau dưới 40 m tính là một ngã tư; chỉ xét đường từ tertiary trở lên."""
import osmium,sys,math,collections
WIDE=(105.28,20.56,106.02,21.39); CORE=(105.74,20.95,105.92,21.10)
MAIN={'motorway','trunk','primary','secondary','tertiary'}; MAIN|={c+'_link' for c in MAIN}
DRIVE=MAIN|{'unclassified','residential','living_street'}
ways=[];sig=[]; tagged_any=collections.Counter()
fp=osmium.FileProcessor(sys.argv[1]).with_locations().with_filter(osmium.filter.KeyFilter('highway'))
for o in fp:
    if o.is_node():
        if o.tags.get('highway')=='traffic_signals': sig.append((o.location.lon,o.location.lat))
    elif o.is_way():
        h=o.tags.get('highway')
        if h not in DRIVE: continue
        ps=[(n.ref,n.location.lon,n.location.lat) for n in o.nodes if n.location.valid()]
        if len(ps)<2: continue
        if not any(WIDE[0]<=x<=WIDE[2] and WIDE[1]<=y<=WIDE[3] for _,x,y in ps): continue
        t=dict(o.tags); ways.append((h,t,ps))
deg=collections.defaultdict(set); mdeg=collections.defaultdict(set); pos={}
for i,(h,t,ps) in enumerate(ways):
    for k,(r,x,y) in enumerate(ps):
        pos[r]=(x,y)
        for j in (k-1,k+1):
            if 0<=j<len(ps):
                deg[r].add(ps[j][0])
                if h in MAIN: mdeg[r].add(ps[j][0])
J=[r for r in mdeg if len(mdeg[r])>=3]      # chỗ các đường từ tertiary trở lên gặp nhau
K=111320; C=math.cos(math.radians(21)); cell=collections.defaultdict(list); par={r:r for r in J}
def f(a):
    while par[a]!=a: par[a]=par[par[a]]; a=par[a]
    return a
xy={r:(pos[r][0]*K*C,pos[r][1]*K) for r in J}
for r in J: cell[int(xy[r][0]//40),int(xy[r][1]//40)].append(r)
for r in J:
    a,b=int(xy[r][0]//40),int(xy[r][1]//40)
    for u in range(a-1,a+2):
        for v in range(b-1,b+2):
            for q in cell[u,v]:
                if q!=r and math.dist(xy[r],xy[q])<40: par[f(r)]=f(q)
cl={r:f(r) for r in J}
app=[] # (cụm, cấp, có làn rẽ, số làn)
def one(t): return t.get('oneway') in('yes','1','true') or t.get('junction')=='roundabout' or t.get('highway','').startswith('motorway')
def num(s):
    try: return int(s)
    except: return None
for h,t,ps in ways:
    if h not in MAIN: continue
    for k in range(len(ps)-1):
        a,b=ps[k][0],ps[k+1][0]
        for (p,q,fw) in((a,b,True),(b,a,False)):
            if q not in cl or cl.get(p)==cl[q]: continue
            if not fw and (one(t)): continue
            if fw and t.get('oneway')=='-1': continue
            tl=t.get('turn:lanes') if one(t) else t.get('turn:lanes:'+('forward' if fw else 'backward'))
            useful=bool(tl) and any(w not in('','none') for l in tl.split('|') for w in l.split(';'))
            n=num(t.get('lanes')); 
            if n and not one(t): n=num(t.get('lanes:'+('forward' if fw else 'backward'))) or n//2
            app.append((cl[q],h.replace('_link',' (nhánh)'),useful,n))
cs=collections.defaultdict(list)
for r in J: cs[cl[r]].append(pos[r])
cen={c:(sum(p[0] for p in v)/len(v),sum(p[1] for p in v)/len(v)) for c,v in cs.items()}
inb=lambda p,b:b[0]<=p[0]<=b[2] and b[1]<=p[1]<=b[3]
sc=collections.defaultdict(list)
for x,y in sig: sc[int(x*K*C//60),int(y*K//60)].append((x*K*C,y*K))
def light(c):
    x,y=cen[c][0]*K*C,cen[c][1]*K; a,b=int(x//60),int(y//60)
    return any(math.dist((x,y),p)<60 for u in range(a-1,a+2) for v in range(b-1,b+2) for p in sc[u,v])
for name,b in(('NỘI THÀNH',CORE),('CẢ VÙNG HÀ NỘI (khung chữ nhật, lẫn chút tỉnh bên)',WIDE)):
    A=[x for x in app if inb(cen[x[0]],b)]; ent=collections.defaultdict(list)
    for x in A: ent[x[0]].append(x)
    L={c for c in ent if light(c)}
    def line(n,E):
        a=[x for c in E for x in ent[c]]; m=[x for x in a if (x[3] or 0)>=2]
        some=sum(any(x[2] for x in ent[c]) for c in E); all_=sum(all(x[2] for x in ent[c]) for c in E)
        print(f"  {n}: {len(E)} ngã tư, có ghi làn ít nhất 1 hướng {some} ({100*some/max(1,len(E)):.1f}%), đủ mọi hướng {all_}; hướng vào {len(a)}, có ghi {sum(x[2] for x in a)} ({100*sum(x[2] for x in a)/max(1,len(a)):.1f}%); hướng >=2 làn {len(m)}, có ghi {sum(x[2] for x in m)}; không rõ số làn {sum(x[3] is None for x in a)}")
    print(name); line('tất cả',list(ent)); line('có đèn',list(L))
    by=collections.defaultdict(lambda:[0,0])
    for x in A: by[x[1]][0]+=1; by[x[1]][1]+=x[2]
    print('  theo cấp:',{k:f"{v[1]}/{v[0]}" for k,v in sorted(by.items())})
    raw=[w for w in ways if any(k.startswith('turn:lanes') for k in w[1]) and any(inb(p[1:],b) for p in w[2])]
    print('  số đoạn đường có thẻ turn:lanes:',len(raw),'| đèn:',sum(inb(p,b) for p in sig))

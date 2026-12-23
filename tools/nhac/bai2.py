"""20 chủ đề còn lại: khai báo giai điệu, hợp âm, nhạc cụ, lớp đệm, bố cục."""
from soan import *
import soan as eng,sys
from bai1 import drums
def split(c): return c.split(',')
def spread(chs,L):
    o=[]
    for i,c in enumerate(chs):
        q=split(c); w=L/len(q)
        if L==3 and len(q)==2: o+= [(i*L,2,q[0]),(i*L+2,1,q[1])]
        else: o+=[(i*L+j*w,w,x) for j,x in enumerate(q)]
    return o
def Pad(lo,hi,v=56): 
    def f(s,k,at,chs,L,st):
        for a,d,c in spread(chs,L):
            st[k]=voice(c,lo,hi,st.get(k)); [s.note(k,at+a,p,d*1.02,v) for p in st[k]]
    return f
def Bass(pat,lo=33,v=78):
    def f(s,k,at,chs,L,st):
        for a,d,c in spread(chs,L):
            r,t=ch(c); b=lo+(r-lo)%12; fifth=(t[2]-t[0])
            for x,iv,ln,w in pat:
                if x<d: s.note(k,at+a+x,b+(fifth if iv==7 else iv),ln,v+w)
    return f
def Arp(idx,step,lo,hi,v=58,d=1.2):
    def f(s,k,at,chs,L,st):
        for a,w,c in spread(chs,L):
            st[k]=voice(c,lo,hi,st.get(k)); q=st[k]+[p+12 for p in st[k]]
            for j,x in enumerate(idx):
                if x is not None and j*step<w: s.note(k,at+a+j*step,q[x%len(q)],d,v+(7 if j==0 else 0))
    return f
def Stab(beats,lo,hi,v=54,d=.3,roll=0,n=4):
    def f(s,k,at,chs,L,st):
        for a,w,c in spread(chs,L):
            st[k]=voice(c,lo,hi,st.get(k))
            for x in beats:
                b,dv=(x if isinstance(x,tuple) else (x,0))
                if b<w: [s.note(k,at+a+b+(j if int(b*2)%2==0 else n-1-j)*roll,p,d,v+dv) for j,p in enumerate(st[k][:n])]
    return f
def Dr(fn): return lambda s,k,at,chs,L,st: drums(s,k,at,len(chs),L,fn)
def Bell(notes,v=48): return lambda s,k,at,chs,L,st: [s.note(k,at+b*L,n,2.5,v) for b,n in notes if b<len(chs)]
BAD=[]
def song(name,bpm,L,tr,sec,layers,form,intro=None,room=1.8,bright=6500,fx=(),lufs=-17,seed=1,sw=0):
    lv={k:v[1] for k,v in tr.items()}; eng.LV[name]=lv
    S={}
    for q,(m,c) in sec.items():
        n,b=mel(m); c=c.split(); assert abs(b-len(c)*L)<1e-6,(name,q,b,len(c)*L)
        acc=0
        for bar in m.split('|'):
            t=mel(bar)[1]; assert abs(t-L)<1e-6,(name,q,'nhịp',bar,t)
        for a,w,x in spread(c,L):                                 # nốt rơi vào đầu hợp âm nên thuộc hợp âm
            r,t=ch(x); pcs={y%12 for y in t}
            for (p,o,d,_) in n:
                if abs(p-a)<.01 and o%12 not in pcs: BAD.append((name,q,a/L+1,x,o%12,'d',d))
                elif a<=p<a+w and d>=1.5 and o%12 not in pcs|{(r+2)%12,(r+9)%12}: BAD.append((name,q,a/L+1,x,o%12,'dài',d))
        S[q]=(n,c)
    bars=(len(intro[0].split()) if intro else 0)+sum(len(S[f[0]][1]) for f in form)
    s=Song(name,bpm,bars*L,seed)
    for k,(prog,_,pan,rev,*o) in tr.items(): s.track(k,prog,1,pan,rev,**(o[0] if o else {}))
    at=0; st={}
    def lay(names,c):
        for k in names.split(): layers[k](s,k.split('.')[0],at,c,L,st)
    if intro: c=intro[0].split(); lay(intro[1],c); at+=len(c)*L
    for q,leads,ls in form:
        n,c=S[q]
        for x in leads.split():
            k,*o=x.split(':'); tr_=int(o[0]) if o else 0; v=int(o[1]) if len(o)>1 else 82; mode=o[2] if len(o)>2 else ''
            nn=[(a+(sw if a%1==.5 else 0),p,d,f) for a,p,d,f in n if mode!='s' or a%2<.01 or d>=1.5]
            s.play(k,nn,v,at,tr=tr_)
        lay(ls,c); at+=len(c)*L
    for f in fx: s.fx.append(f)
    s.render(room,bright=bright,lufs=lufs)
def D(**k): return dict(k)
DRUM=lambda **k: D(drum=True,**k)
# ---- trống
def waltz(b,r): return [(0,36,62),(1,42,40),(2,42,36),(1,37,30)]+([(2.5,42,30)] if b%4==3 else [])
def sleigh(b,r): return [(x,83,62 if x%2==0 else 48) for x in range(4)]+[(x+.5,83,34) for x in range(4)]+[(0,36,66),(2,36,54),(1,40,44),(3,40,48)]+([(3.5,40,40),(3.75,40,46)] if b%4==3 else [])
def island(b,r): return [(0,36,66),(2,36,58),(1.5,37,44),(3,37,48)]+[(x/2,82 if x%2 else 70,46 if x%2==0 else 34) for x in range(8)]+[(x,n,48) for x,n in ((.5,64),(1,63),(2.5,64),(3.5,62))]
def hop(b,r): return [(0,36,88),(1.75,36,50),(2.5,36,70),(1,38,70),(3,38,74)]+[(x/2,42,46 if x%2==0 else 34) for x in range(8)]+([(3.75,46,36)] if b%4==3 else [])
def country(b,r): return [(0,36,76),(2,36,70),(1,38,56),(3,38,60)]+[(x/2,42,40 if x%2==0 else 28) for x in range(8)]+([(3.25,38,40),(3.5,38,48),(3.75,38,54)] if b%4==3 else [])
def darb(b,r): return [(0,64,84),(.5,62,46),(1,62,60),(1.5,64,66),(2,64,80),(2.75,62,40),(3,62,66),(3.5,62,48)]+[(x/2,54,24 if x%2 else 36) for x in range(8)]+([(3.25,63,50),(3.75,63,56)] if b%2 else [])
def tribal(b,r): return [(0,41,92),(1,43,64),(1.5,41,72),(2,45,74),(2.5,43,56),(3,41,84),(3.5,47,60)]+[(x/2,70,30 if x%2 else 44) for x in range(8)]+[(0,64,60),(1.5,63,52),(2.5,63,50)]+([(3.25,48,66),(3.75,50,74)] if b%4==3 else [])
def pop(b,r): return [(0,36,82),(2,36,74),(2.5,36,54),(1,39,48),(3,39,54),(1,38,48),(3,38,54)]+[(x/2,42,42 if x%2==0 else 30) for x in range(8)]+([(0,49,50)] if b%8==0 else [])
def funk(b,r): return [(0,36,100),(.75,36,58),(2.5,36,86),(1,38,92),(3,38,96),(1.75,38,34),(2.25,38,32)]+[(x/4,42,58 if x%4==0 else 32 if x%2 else 46) for x in range(16)]+([(3.5,46,58)] if b%2 else [])+([(0,49,76)] if b%8==0 else [])+([(3.25,45,76),(3.5,45,80),(3.75,41,84)] if b%8==7 else [])
def march(b,r): return [(0,36,88),(2,36,82),(1,38,58),(1.5,38,44),(1.75,38,48),(3,38,64),(3.25,38,44),(3.5,38,50),(3.75,38,54),(0,42,40),(1,42,40),(2,42,40),(3,42,40)]+([(0,49,66)] if b%4==0 else [])+[(1,39,46),(3,39,50)]
def chip(b,r): return [(0,36,88),(1,40,66),(2,36,84),(2.5,36,60),(3,40,70)]+[(x/2,42,44 if x%2 else 34) for x in range(8)]+([(3.5,40,56),(3.75,40,62)] if b%4==3 else [])
def spook(b,r): return [(0,35,60),(1,77,40),(2,76,36)]+([(2.5,77,34)] if b%2 else [])+([(0,52,30)] if b%8==0 else [])
B2=lambda a=1.8:[(0,0,a,4),(2,7,a,-6)]
def nz(kind,lvl):
    if kind in('rain','sea','night'): return noise(kind,lvl)
    def f(M,s):
        w=s.np.randn(M,2); T=np.arange(M)/SR
        if kind=='wind':
            a=.5+.3*np.sin(2*np.pi*T/11)+.2*np.sin(2*np.pi*T/7.3+1); x=signal.sosfilt(signal.butter(1,[160,900],'bp',fs=SR,output='sos'),w,axis=0)*(a**2)[:,None]*.12
        elif kind=='crowd':
            x=signal.sosfilt(signal.butter(2,[350,2400],'bp',fs=SR,output='sos'),w,axis=0)*(.6+.25*np.sin(2*np.pi*T/6.1)+.15*np.sin(2*np.pi*T/2.7))[:,None]*.05
        elif kind=='bird':
            x=np.zeros((M,2)); t=.5
            while t<M/SR-2:
                f0=s.np.uniform(2600,4600); p=s.np.uniform(.1,.9); g=s.np.uniform(.008,.03)
                for j in range(s.np.randint(2,7)):
                    n=int(s.np.uniform(.05,.12)*SR); q=np.arange(n)/n; i=int((t+j*s.np.uniform(.1,.16))*SR); d=np.sin(2*np.pi*np.cumsum(f0*(1+.25*np.sin(np.pi*q*s.np.uniform(1,2.5))))/SR)*np.sin(np.pi*q)**2*g; x[i:i+n,0]+=d*(1-p); x[i:i+n,1]+=d*p
                t+=s.np.uniform(1.2,4.5)
        return eng.level(x,kind,lvl),1,.5
    return f
T={}
T['xmas']=lambda:song('xmas',176,4,D(box=(10,0,-.1,.4),cel=(8,-6,.4,.5),str=(48,-7,0,.45),brs=(61,-10,-.3,.4),piz=(45,-9,.4,.3),bass=(43,-7,0,.15),dr=(48,-8,.1,.3,DRUM()),bell=(14,-15,.3,.5),choir=(52,-12,0,.6)),
 {'J':("E5:1 E5:1 E5:2|E5:1 E5:1 E5:2|E5:1 G5:1 C5:1.5 D5:.5|E5:4|F5:1 F5:1 F5:1.5 F5:.5|F5:1 E5:1 E5:1 E5:.5 E5:.5|E5:1 D5:1 D5:1 E5:1|D5:2 G5:2|E5:1 E5:1 E5:2|E5:1 E5:1 E5:2|E5:1 G5:1 C5:1.5 D5:.5|E5:4|F5:1 F5:1 F5:1.5 F5:.5|F5:1 E5:1 E5:1 E5:.5 E5:.5|G5:1 G5:1 F5:1 D5:1|C5:4","C C C C F F,C C,D7 G C C C C F F,C G7 C"),
  'K':("G5:1.5 F5:.5 E5:1 D5:1|C5:1 D5:1 E5:1 C5:1|D5:.5 E5:.5 F5:.5 D5:.5 E5:1.5 D5:.5|C5:1 B4:1 C5:2|G5:1.5 F5:.5 E5:1 D5:1|C5:1 D5:1 E5:1 C5:1|D5:.5 E5:.5 F5:.5 D5:.5 E5:1.5 D5:.5|C5:1 B4:1 C5:2|D5:1.5 E5:.5 F5:1 D5:1|E5:1.5 F5:.5 G5:1 D5:1|E5:.5 F#5:.5 G5:1 A5:.5 B5:.5 C6:1|B5:1 A5:1 G5:2|G5:1.5 F5:.5 E5:1 D5:1|C5:1 D5:1 E5:1 C5:1|A5:.5 A5:.5 A5:.5 A5:.5 G5:1.5 F5:.5|E5:1 D5:1 C5:2","C C G7,C Gsus4,C C C G7,C Gsus4,C G7 C Em,Am G C C F,C Gsus4,C")},
 D(str=Pad(55,76),piz=Stab([1,3],57,72),bass=Bass(B2()),dr=Dr(sleigh),bell=Bell([(0,84),(8,79)]),choir=Pad(60,79,50),cel=Arp([4,3,5,3,4,3,5,3],.5,60,74,50,.7)),
 [('J','box','bass piz bell'),('K','cel:12:70 box:0:78','bass piz str dr'),('J','brs:0:84 box:12:70','bass str dr bell piz'),('K','str:0:88 cel:12:60:s','bass piz dr choir'),('J','brs:0:88 box:12:76 str:0:70','bass choir dr bell piz')],('C Am F G7','bass dr cel'),2.0)
T['halloween']=lambda:song('halloween',138,3,D(cel=(8,0,-.2,.5),box=(10,-6,.3,.5),bsn=(70,-3,.2,.3),oo=(53,-5,0,.7),org=(19,-13,-.3,.6),piz=(45,-7,.4,.3),bass=(43,-6,0,.2),str=(44,-12,0,.5),dr=(48,-10,.2,.4,DRUM())),
 {'A':("E5:1 A5:1 G#5:1|A5:2 E5:1|F5:1 E5:1 D#5:1|E5:3|D5:1 F5:1 A5:1|G#5:2 E5:1|E5:1 D5:1 B4:1|A4:3","Am Am F E Dm E E7 Am"),'B':("C6:2 B5:1|A5:2 E5:1|A5:2 G5:1|F5:3|B5:2 A5:1|G#5:2 F5:1|E5:1 F5:1 G#5:1|A5:3","Am Am F Dm E7 E7 E7 Am"),
  'C':("A4:1.5 B4:.5 C5:1|E5:2 C5:1|D5:1.5 C5:.5 B4:1|G#4:3|F5:1.5 E5:.5 D5:1|C5:2 A4:1|B4:1 C5:1 G#4:1|A4:3","Am Am E7 E Dm Am E7 Am")},
 D(piz=Stab([1,2],57,72,56),bass=Bass([(0,0,1.2,4)],36),str=Pad(57,76,50),org=Pad(48,67,46),dr=Dr(spook)),
 [('A','cel','bass'),('A','cel box:12:60','bass piz dr'),('C','bsn','bass piz dr'),('B','oo','bass piz str dr'),('A','cel bsn:-12:66','bass piz str dr'),('C','box:12:80 bsn','bass piz dr org'),('B','oo cel:0:64','bass piz str dr org'),('A','cel box:12:66','bass piz str'),],('Am Am E7 Am','bass piz'),2.6,fx=[nz('wind',.6)])
T['stars']=lambda:song('stars',62,4,D(cel=(8,-3,.25,.6),ep=(4,0,-.1,.5),harp=(46,-6,-.4,.5),pad=(89,-8,0,.5),str=(49,-8,.1,.6),bass=(32,-11,0,.2),vc=(42,-7,-.25,.5)),
 {'A':("B4:2 E5:2|G#5:3 F#5:1|E5:2 C#5:2|B4:4|A4:2 C#5:2|E5:3 D#5:1|C#5:2 F#5:2|B4:4","E C#m7 AM7 E F#m7 AM7 F#m7 Bsus4"),'B':("G#5:3 B5:1|A5:2 E5:2|F#5:3 E5:1|D#5:4|E5:3 G#5:1|C#5:2 B4:2|A4:2 B4:1 C#5:1|B4:4","C#m7 AM7 F#m7 B C#m7 AM7 F#m7 E")},
 D(harp=Arp([0,1,2,3,4,5,4,3],.5,47,66,50,2.6),pad=Pad(52,71,54),str=Pad(56,76,48),bass=Bass([(0,0,3.8,0)],33,66)),
 [('A','ep','harp pad bass'),('B','vc:-12:78 cel:12:50:s','harp pad str bass'),('A','ep cel:12:56:s','harp pad str bass')],('Eadd9 AM7 C#m7 Bsus4','harp pad'),3.0)
T['village']=lambda:song('village',84,4,D(flute=(75,0,.1,.45),koto=(107,-3,-.35,.3),gtr=(24,-8,.35,.25),str=(48,-10,0,.5),bass=(32,-8,0,.12),pc=(0,-13,.2,.3,DRUM()),kal=(108,-10,.45,.4)),
 {'A':("C5:1 D5:.5 F5:.5 G5:2v|A5:1 G5:.5 F5:.5 D5:2|F5:1 G5:.5 F5:.5 D5:1 C5:1|D5:3v r:1|C5:.5 D5:.5 F5:1 A5:1 G5:1|F5:1 G5:.5 A5:.5 C6:2~v|A5:1 G5:.5 F5:.5 G5:1 D5:1|F5:3v r:1","F Dm Bb Gm7 F F F,Gm7 F"),'B':("A5:2~v C6:1 A5:1|G5:3v r:1|F5:1 G5:1 A5:1 F5:1|D5:3v r:1|D5:.5 F5:.5 G5:1 A5:1 C6:1|D6:2~v C6:1 A5:1|G5:1 A5:.5 G5:.5 F5:1 D5:1|F5:4v","F C Dm Bb Dm,F Bb Gm7,Bb F")},
 D(gtr=Arp([0,2,3,4,3,2,3,2],.5,50,67,54,1.4),str=Pad(55,74,50),bass=Bass(B2()),pc=Dr(lambda b,r:[(0,77,50),(1.5,76,38),(2,77,46),(3,76,42)]+[(x+.5,70,30) for x in range(4)]),kal=Arp([None,4,None,5,None,3,None,4],.5,60,76,48,.8)),
 [('A','flute','gtr bass'),('A','koto','gtr bass pc kal'),('B','flute koto:-12:58','gtr bass pc str'),('A','koto flute:0:60:s','gtr bass pc str kal'),('B','flute','gtr bass str')],('F Dm','gtr'),2.0,fx=[nz('bird',.7)])
T['beach']=lambda:song('beach',108,4,D(stl=(114,0,.15,.35),mar=(12,-2,-.3,.3),uke=(24,-5,.4,.2,D(lo=180)),bass=(33,-6,0,.06),dr=(0,-9,0,.2,DRUM()),str=(50,-14,0,.5),flute=(73,-3,-.1,.35)),
 {'A':("E5:1 G5:.5 A5:1 G5:.5 E5:1|C5:1 D5:.5 E5:1.5 r:1|F5:1 A5:.5 C6:1 A5:.5 F5:1|G5:3 r:1|E5:1 G5:.5 A5:1 G5:.5 C6:1|B5:.5 A5:.5 G5:1 E5:2|F5:.5 E5:.5 D5:1 G5:1 B4:1|C5:3 r:1","C Am F G C Em Dm7,G7 C"),'B':("A5:1.5 G5:.5 F5:1 E5:1|D5:.5 E5:.5 F5:1 A5:2|G5:1.5 F5:.5 E5:1 D5:1|C5:.5 D5:.5 E5:1 G5:2|A5:1 C6:1 A5:1 F5:1|E5:1 G5:1 E5:1 C5:1|D5:1 F5:1 A5:1 G5:1|B5:3 r:1","F Dm7 C C F C Dm7 G")},
 D(uke=Stab([(0,8),(1,0),1.5,(2.5,2),3,3.5],60,74,58,.35,.018),bass=Bass([(0,0,1.2,6),(1.5,7,.45,-4),(2,0,.9,0),(3,7,.9,-2)]),dr=Dr(island),str=Pad(58,76,46)),
 [('A','mar','uke bass'),('A','stl','uke bass dr'),('B','flute mar:0:60:s','uke bass dr str'),('A','stl mar:12:58','uke bass dr'),('B','stl','uke bass dr str'),('A','flute stl:0:70','uke bass dr str')],('C F','uke'),1.5,fx=[nz('sea',.9)],sw=.05)
T['ocean']=lambda:song('ocean',66,4,D(vc=(42,0,-.15,.5),flute=(73,-2,.2,.6),harp=(46,-5,-.4,.5),str=(49,-8,.1,.6),pad=(91,-11,0,.6),bass=(43,-11,0,.3),cel=(8,-13,.5,.7)),
 {'A':("F#5:2 A5:2|E5:3 D5:1|F#5:1 E5:1 D5:1 A4:1|B4:4|D5:2 F#5:2|A5:3 G5:1|G5:2 E5:2|D5:4","D A Bm7 GM7 Bm7 D Em7,A D"),'B':("B5:3 A5:1|F#5:2 D5:2|G5:3 F#5:1|E5:4|G5:2 B5:2|A5:2 F#5:2|E5:1 F#5:1 G5:1 E5:1|F#5:4","GM7 D Em7 A GM7 D A7 Dadd9")},
 D(harp=Arp([0,1,2,3,4,5,6,5,4,3,4,5,4,3,2,1],.25,50,68,46,1.8),str=Pad(57,76,48),pad=Pad(50,69,50),bass=Bass([(0,0,3.8,0)],33,64),cel=Arp([None]*5+[5,6,7],.5,62,78,44,2)),
 [('A','flute','harp pad bass'),('B','vc:-12','harp str bass'),('A','vc:-12 flute:0:60:s','harp str bass cel'),],('D GM7 Bm7 A','harp pad'),2.8,fx=[nz('sea',1.1)])
T['space']=lambda:song('space',88,4,D(lead=(80,-1,.1,.5,D(hi=3200)),pad=(95,-5,0,.6),sw=(89,-6,0,.5),arp=(81,-8,-.35,.45,D(hi=2600)),arp2=(88,-9,.4,.5),bass=(38,-6,0,.05,D(hi=900)),dr=(25,-11,0,.25,DRUM()),choir=(52,-10,0,.7)),
 {'A':("E5:3 B4:1|G5:3 E5:1|D5:2 B4:2|A4:4|E5:2 G5:2|B5:3 A5:1|G5:2 F#5:2|E5:4","Em CM7 G D Em CM7 Em,Bm7 Em"),'B':("B5:3 A5:1|G5:4|A5:3 G5:1|F#5:4|G5:2 E5:2|D5:2 G5:2|F#5:1 G5:1 A5:1 F#5:1|B5:4","Em CM7 Am7 D CM7 G D Em")},
 D(pad=Pad(52,71,56),sw=Pad(55,76,52),arp=Arp([0,2,3,4,5,4,3,2,0,2,3,4,6,4,3,2],.25,52,67,50,.3),arp2=Arp([4,None,5,None,6,None,5,None],.5,60,76,46,.6),bass=Bass([(x/2,0,.42,6 if x%4==0 else -6) for x in range(8)],28,70),dr=Dr(lambda b,r:[(0,36,80),(2.5,36,56),(2,38,58)]+[(x/2,42,30) for x in range(8)]),choir=Pad(60,79,52)),
 [('A','lead','pad arp'),('B','lead','pad arp bass arp2 dr'),('A','lead arp2:12:60:s','sw arp bass dr choir'),('B','lead','pad sw arp bass dr choir'),('A','lead','pad arp')],('Em CM7 G D','pad arp'),3.0)
T['forest']=lambda:song('forest',126,3,D(ob=(68,0,.15,.4),cl=(71,-1,-.2,.4),kal=(108,-3,.35,.35),harp=(46,-6,-.4,.4),str=(48,-8,0,.5),bass=(43,-8,0,.2),piz=(45,-9,.3,.3)),
 {'A':("D5:1 G5:1 A5:1|B5:2 A5:1|G5:1 E5:1 D5:1|E5:3|C5:1 E5:1 G5:1|A5:2 G5:1|F#5:1 E5:1 F#5:1|G5:3","G G Em C C D D G"),'B':("E5:2 G5:1|B5:2 G5:1|A5:1 G5:1 E5:1|D5:3|E5:1 G5:1 C6:1|B5:2 G5:1|A5:1 B5:1 A5:1|D5:3","Em Em Am7 G C G D D7"),'C':("G5:2 E5:1|D5:2 B4:1|C5:1 D5:1 E5:1|G5:3|A5:2 G5:1|E5:2 C5:1|D5:1 E5:1 F#5:1|G5:3","C G Am7 C Am7 C D G")},
 D(harp=Arp([0,2,3,4,3,2],.5,50,67,52,1.6),str=Pad(55,76,50),bass=Bass([(0,0,2.4,0)],36,70),piz=Stab([1,2],58,72,48),kal=Arp([4,5,6,5,4,3],.5,60,74,52,.8)),
 [('A','kal','harp'),('A','cl','harp bass kal'),('B','ob','harp bass str'),('C','cl ob:12:54:s','harp bass piz kal'),('A','ob cl:-12:60','harp bass str piz'),('B','cl','harp bass str kal'),('C','ob','harp bass str piz'),('A','kal:0:84 cl:0:58','harp bass str')],('G C G D','harp'),2.2,fx=[nz('bird',1.1),nz('wind',.25)])
T['sakura']=lambda:song('sakura',66,4,D(koto=(107,0,-.25,.4),shaku=(77,-1,.2,.6,D(hi=7500)),sham=(106,-9,.4,.3),str=(49,-8,0,.6),harp=(46,-8,-.45,.5),bass=(32,-11,0,.2),bell=(14,-18,.4,.7)),
 {'A':("A4:1 B4:1 C5:2v|A4:1 B4:.5 F4:.5 E4:2|A4:.5 B4:.5 C5:1 E5:1.5 C5:.5|B4:3v r:1|C5:1 E5:1 F5:1.5 E5:.5|C5:1 B4:.5 C5:.5 A4:2v|F4:1 A4:.5 B4:.5 C5:1 B4:1|A4:3v r:1","Am FM7 Am Em FM7 Am FM7 Am"),'B':("E5:2~v F5:1 E5:1|C5:1 E5:1 B4:2v|A5:2~ F5:1 E5:1|E5:3v r:1|F5:1.5 E5:.5 C5:1 B4:1|A4:1 C5:1 E5:2v|F5:.5 E5:.5 C5:1 B4:1 C5:1|A4:4v","Am Am,Em Dm Am FM7 Am FM7,Em Am")},
 D(harp=Arp([0,1,2,3,4,3,2,1],.5,45,64,46,2.2),str=Pad(52,72,48),bass=Bass([(0,0,3.6,0)],33,62),sham=Stab([(0,4),2.5],57,72,46,.6,.03,3),bell=Bell([(0,81),(4,76)],44)),
 [('A','koto','harp bell'),('B','shaku','harp str bass'),('A','koto shaku:12:50:s','harp str bass sham'),('B','shaku koto:-12:60','harp str bass bell')],('Am FM7','harp'),2.8,fx=[nz('wind',.3)])
T['city']=lambda:song('city',90,4,D(sax=(66,0,.1,.4,D(hi=6500)),ep=(4,-4,-.2,.25),gtr=(26,-9,.45,.25),bass=(33,-4,0,.04,D(hi=2200)),dr=(0,-6,0,.15,DRUM(hi=9500)),pad=(89,-12,0,.5),tp=(59,-3,-.2,.45)),
 {'A':("r:.5 D5:.5 F5:.5 A5:1 G5:.5 F5:1|E5:1.5 C#5:.5 A4:2|r:.5 D5:.5 F5:.5 G5:.5 A5:1 C6:1|A5:3 r:1|r:.5 A5:.5 Bb5:.5 A5:1 G5:.5 F5:1|E5:1 G5:1 C#5:2|D5:.5 E5:.5 F5:1 E5:1 C5:1|D5:3 r:1","BbM7 A7 Dm9 Dm7 BbM7 A7 Dm7,C Dm9"),'B':("F5:1.5 G5:.5 A5:2|G5:1 F5:.5 E5:.5 D5:2|E5:1.5 F5:.5 G5:2|A5:3 r:1|Bb5:1.5 A5:.5 G5:1 F5:1|A5:1.5 G5:.5 F5:1 D5:1|G5:1 F5:.5 E5:.5 C#5:1 E5:1|D5:3 r:1","FM7 Gm7 C7 FM7 Gm7 Dm7 A7 Dm9")},
 D(ep=Stab([(0,6),1.6,2.6],53,71,56,1.1,.015),gtr=Arp([None,3,None,4,None,None,2,None],.5,57,72,50,.5),bass=Bass([(0,0,1.3,8),(1.6,0,.35,-10),(2.6,7,.35,-6),(3,0,.9,0)],28,80),dr=Dr(hop),pad=Pad(57,76,46)),
 [('A','sax:-12','ep bass dr'),('B','tp','ep bass dr pad'),('A','sax:-12 ep:0:58:s','ep bass dr gtr'),('B','sax:-12','ep bass dr pad gtr'),('A','tp','ep bass dr pad gtr')],('BbM7 A7 Dm9 Dm7','ep'),1.4,sw=.09)
T['farm']=lambda:song('farm',116,4,D(fid=(110,0,.2,.3),ban=(105,-1,-.3,.2),har=(22,-2,.05,.3),gtr=(25,-6,.4,.2),bass=(32,-5,0,.06),dr=(0,-10,0,.2,DRUM()),str=(48,-15,0,.5)),
 {'A':("B4:.5 D5:.5 G5:1 G5:.5 A5:.5 B5:1|G5:.5 A5:.5 E5:1 D5:2|C5:.5 E5:.5 G5:1 G5:.5 E5:.5 D5:1|A4:3 r:1|B4:.5 D5:.5 G5:1 G5:.5 A5:.5 B5:1|C6:.5 B5:.5 A5:1 G5:2|F#5:.5 G5:.5 A5:1 D5:1 F#5:1|G5:3 r:1","G C,G C D G Am,G D G"),'B':("B5:1 B5:.5 A5:.5 G5:1 B5:1|C6:1 C6:.5 B5:.5 A5:2|A5:1 A5:.5 G5:.5 F#5:1 A5:1|B5:3 r:1|D6:1 B5:1 G5:1 B5:1|C6:1 A5:1 E5:2|D5:.5 E5:.5 F#5:.5 G5:.5 A5:1 F#5:1|G5:3 r:1","G Am D G G Am D G")},
 D(gtr=Stab([(1,2),(3,4),(3.5,-8)],55,71,56,.45,.012),bass=Bass([(0,0,.9,4),(2,7,.9,-2)]),dr=Dr(country),ban=Arp([0,3,4,2,3,4,1,4],.5,55,70,60,.4),str=Pad(57,74,46)),
 [('A','ban','gtr bass'),('A','fid','gtr bass dr ban'),('B','har','gtr bass dr'),('A','fid ban:0:64','gtr bass dr'),('B','fid har:0:62:s','gtr bass dr ban str'),('A','har','gtr bass dr ban'),('A','ban fid:0:74','gtr bass dr str')],('G C G D','gtr ban'),1.2,fx=[nz('bird',.5)])
T['desert']=lambda:song('desert',98,4,D(oud=(24,0,-.2,.3),ney=(75,-2,.2,.5),sit=(104,-5,.35,.35),str=(48,-7,0,.5),bass=(32,-7,0,.1),pc=(0,-6,.05,.25,DRUM()),drone=(89,-12,0,.5)),
 {'A':("A4:1 Bb4:.5 A4:.5 G4:1 F#4:1|G4:.5 A4:.5 Bb4:1~ A4:2v|D5:1 C5:.5 Bb4:.5 A4:1 G4:1|F#4:1 G4:.5 F#4:.5 Eb4:1 D4:1|A4:.5 Bb4:.5 C5:1 D5:1.5 C5:.5|Eb5:1~ D5:.5 C5:.5 Bb4:1 A4:1|Bb4:.5 A4:.5 G4:.5 F#4:.5 G4:1 Eb4:1|D4:3v r:1","D Gm,D Gm D D Cm,Gm Gm,Cm D"),'B':("D5:2~v Eb5:1 D5:1|C5:1 Bb4:.5 C5:.5 D5:2v|F#5:1~ G5:1 F#5:.5 Eb5:.5 D5:1|Eb5:3v r:1|G5:1 F#5:.5 Eb5:.5 D5:1 C5:1|Bb4:.5 C5:.5 D5:1 C5:1 Bb4:1|A4:1 Bb4:.5 A4:.5 G4:1 F#4:1|D5:4v","D Cm,Gm D Cm Cm Gm D D")},
 D(str=Pad(50,69,52),bass=Bass([(0,0,1.3,6),(1.5,0,.45,-8),(2,0,.9,0),(3.5,7,.45,-10)],28),pc=Dr(darb),sit=Arp([0,None,2,3,None,2,3,None],.5,50,66,52,.9),drone=lambda s,k,at,c,L,st:[s.note(k,at+i*8,p,8.2,52) for i in range(len(c)*L//8) for p in (50,57)]),
 [('A','oud','drone pc'),('B','ney','drone pc bass sit'),('A','oud:0:88 sit:12:56','pc bass str'),('B','ney oud:-12:64','pc bass str sit'),('A','oud ney:12:52:s','pc bass str drone')],('D D','drone sit'),1.8,fx=[nz('wind',.8)])
T['dino']=lambda:song('dino',104,4,D(bsn=(70,0,.1,.3),mar=(12,-2,-.3,.3),hrn=(60,-2,.2,.45),tuba=(58,-7,0,.2),trb=(57,-6,-.2,.35),dr=(48,-5,0,.35,DRUM()),str=(48,-9,0,.5),piz=(45,-9,.4,.3)),
 {'A':("E4:1 G4:.5 A4:.5 B4:1 A4:1|G4:.5 A4:.5 G4:.5 E4:.5 D4:2|E4:1 G4:.5 A4:.5 B4:1 D5:1|B4:3 r:1|E5:1 D5:.5 B4:.5 A4:1 G4:1|A4:.5 B4:.5 A4:.5 G4:.5 E4:2|G4:1 A4:1 B4:1 D4:1|E4:3 r:1","Em Em,D Em G Em Am,C G,Bm Em"),'B':("B4:1.5 D5:.5 E5:2|D5:1 B4:1 G4:2|A4:1.5 C5:.5 E5:2|D5:3 r:1|G5:1.5 F#5:.5 E5:1 D5:1|C5:1 E5:1 A4:2|B4:1 D5:1 F#5:1 D#5:1|E5:3 r:1","Em G Am D Em Am Bm,B Em")},
 D(tuba=Bass([(0,0,.8,8),(2,7,.8,0),(3,0,.4,-8)],28,80),dr=Dr(tribal),str=Pad(52,71,54),piz=Stab([1,1.5,3],55,71,54),mar=Arp([0,2,3,2,4,2,3,2],.5,52,66,56,.3)),
 [('A','bsn','tuba piz'),('A','mar:12 bsn:-12:70','tuba piz dr'),('B','hrn','tuba dr str mar'),('A','bsn hrn:0:60:s','tuba dr piz mar'),('B','trb hrn:12:70','tuba dr str mar'),('A','mar:12 trb:0:74','tuba dr str piz')],('Em Em','dr tuba'),1.8)
T['candy']=lambda:song('candy',126,4,D(xy=(13,0,-.2,.3),box=(10,-2,.3,.4),cl=(71,-2,.1,.35),piz=(45,-5,.4,.25),bass=(32,-7,0,.08),dr=(0,-11,0,.2,DRUM()),gl=(9,-13,-.4,.5),str=(48,-13,0,.4)),
 {'A':("C5:.5 F5:.5 A5:.5 F5:.5 C6:1 A5:1|Bb5:.5 A5:.5 G5:.5 F5:.5 G5:2|C5:.5 E5:.5 G5:.5 E5:.5 Bb5:1 G5:1|A5:.5 G5:.5 F5:.5 E5:.5 F5:2|D5:.5 F5:.5 Bb5:.5 F5:.5 D6:1 Bb5:1|C6:.5 Bb5:.5 A5:.5 G5:.5 A5:2|G5:.5 A5:.5 Bb5:.5 G5:.5 E5:1 C5:1|F5:3 r:1","F Gm,C C7 F Bb F C7 F"),'B':("A5:1 A5:.5 Bb5:.5 C6:2|D6:1 C6:.5 Bb5:.5 A5:2|G5:1 G5:.5 A5:.5 Bb5:2|C6:1 Bb5:.5 A5:.5 G5:2|A5:1 F5:1 D5:1 F5:1|G5:1 E5:1 C5:2|D5:.5 E5:.5 F5:.5 G5:.5 B5:1 D5:1|C5:3 r:1","F Bb,F Gm C Dm C Dm,G C7")},
 D(piz=Stab([.5,1.5,2.5,3.5],57,73,56,.25),bass=Bass([(0,0,.7,4),(2,7,.7,-2)]),dr=Dr(pop),gl=Bell([(0,89),(4,84)],50),str=Pad(58,76,46)),
 [('A','box','piz bass'),('A','xy','piz bass dr'),('B','cl gl:12:44:s','piz bass dr str'),('A','xy box:12:60','piz bass dr'),('B','xy cl:-12:66','piz bass dr str'),('A','cl xy:12:56','piz bass dr gl'),('A','box xy:0:70','piz bass dr str')],('F C7','piz bass'),1.6,sw=.06)
T['band']=lambda:song('band',110,4,D(gtr=(29,-1,.25,.25,D(hi=5500)),brs=(61,0,-.15,.3),sax=(65,-1,.1,.3),org=(16,-8,-.4,.25),rh=(28,-8,.5,.15),bass=(33,-3,0,.03),dr=(16,-3,0,.14,DRUM())),
 {'A':("A4:.5 C5:.5 D5:.5 E5:1 D5:.5 C5:.5 A4:.5|G4:.5 A4:1 r:.5 C5:.5 D5:.5 C5:1|A4:.5 C5:.5 D5:.5 E5:1 G5:.5 E5:1|D5:1.5 C5:.5 A4:2|A5:1 G5:.5 E5:1 D5:.5 E5:1|G5:.5 E5:.5 D5:.5 C5:1 A4:.5 C5:1|D5:.5 E5:.5 D5:.5 C5:.5 B4:1 G4:1|A4:3 r:1","Am7 C,Am7 Am7 D7 Am7 C6 D7,G Am7"),'B':("F5:1.5 E5:.5 C5:2|G5:1.5 F5:.5 D5:2|E5:1 G5:1 A5:1 G5:1|E5:3 r:1|F5:1.5 G5:.5 A5:2|G5:1 B5:1 D5:2|C5:.5 D5:.5 E5:1 G#5:1 B5:1|A5:3 r:1","FM7 G Am7 Am7 FM7 G Am,E7 Am7")},
 D(org=Pad(57,74,52),rh=Stab([(.5,2),(1.25,-6),(2.5,0),(3.25,-4),(3.75,-8)],57,73,58,.16),bass=Bass([(0,0,.6,10),(.75,0,.2,-8),(1.5,12,.3,-4),(2,0,.45,2),(2.5,7,.4,-4),(3.5,10,.4,-8)],28,86),dr=Dr(funk),brs=Stab([(0,10),(1.5,4)],60,77,72,.25)),
 [('A','gtr','rh bass dr'),('A','sax','rh bass dr org'),('B','brs','rh bass dr org'),('A','gtr sax:0:66','rh bass dr brs'),('B','sax brs:0:60:s','rh bass dr org'),('A','gtr:12:86','rh bass dr org brs')],('Am7 Am7 D7 Am7','rh bass dr'),1.1)
T['football']=lambda:song('football',124,4,D(tp=(56,0,.15,.35),brs=(61,-3,-.1,.35),hrn=(60,-5,-.35,.4),tuba=(58,-6,0,.15),dr=(48,-3,0,.3,DRUM()),str=(48,-9,.2,.45),pic=(72,-7,.4,.35),bell=(14,-16,.3,.5)),
 {'A':("Bb4:1 D5:.5 F5:.5 Bb5:2|A5:.5 G5:.5 F5:1 D5:2|Eb5:1 G5:.5 Bb5:.5 A5:1 G5:1|F5:3 r:1|Bb4:1 D5:.5 F5:.5 Bb5:2|C6:.5 Bb5:.5 G5:1 Eb5:2|F5:.5 G5:.5 A5:1 C6:1 A5:1|Bb5:3 r:1","Bb F,Bb Eb F Bb Cm,Eb F Bb"),'B':("D6:1.5 C6:.5 Bb5:2|G5:1 A5:.5 Bb5:.5 C6:2|A5:1.5 G5:.5 F5:2|D5:1 Eb5:.5 F5:.5 G5:2|Eb5:1 G5:1 Bb5:1 G5:1|F5:1 Bb5:1 D6:2|C6:1 Bb5:1 A5:1 G5:1|F5:3 r:1","Gm Gm,F F Bb,Eb Eb Bb F7 F")},
 D(tuba=Bass([(0,0,.7,8),(1,7,.5,-6),(2,0,.7,2),(3,7,.5,-6)],29,82),dr=Dr(march),hrn=Stab([.5,1.5,2.5,3.5],53,69,58,.3),str=Pad(58,77,56),bell=Bell([(0,82),(4,77)],56)),
 [('A','tp','tuba dr'),('A','tp brs:-12:70','tuba dr hrn'),('B','brs','tuba dr hrn str'),('A','tp pic:12:70','tuba dr hrn bell'),('B','tp brs:-12:74','tuba dr hrn str'),('A','brs pic:12:76 tp:0:80','tuba dr hrn str bell')],('Bb F','dr tuba'),1.9,fx=[nz('crowd',1)])
T['game']=lambda:song('game',148,4,D(sq=(80,0,-.15,.12),sq2=(80,-6,.4,.15),tri=(38,-4,0,.02),dr=(25,-6,0,.08,DRUM()),arp=(80,-10,.3,.2),pad=(90,-13,0,.4),gl=(9,-13,.1,.4)),
 {'A':("C5:.5 E5:.5 G5:.5 C6:.5 B5:.5 G5:.5 E5:1|A5:.5 F5:.5 C5:.5 F5:.5 A5:1 G5:1|E5:.5 G5:.5 C6:.5 D6:.5 E6:1 C6:1|D6:1.5 B5:.5 G5:2|C5:.5 E5:.5 G5:.5 C6:.5 B5:.5 G5:.5 E5:1|A5:.5 C6:.5 A5:.5 F5:.5 D5:1 F5:1|E5:.5 G5:.5 B5:.5 G5:.5 F5:.5 D5:.5 B4:1|C5:3 r:1","C F C G C F,Dm Em,G7 C"),'B':("A5:1 C6:.5 A5:.5 E5:2|G5:1 B5:.5 G5:.5 D5:2|F5:1 A5:.5 F5:.5 C5:2|E5:.5 F5:.5 G5:.5 A5:.5 B5:2|A5:1 C6:.5 A5:.5 E6:2|D6:1 B5:.5 G5:.5 B5:2|C6:.5 B5:.5 A5:.5 G5:.5 F5:.5 E5:.5 D5:.5 B4:.5|G5:3 r:1","Am G F C,Em Am G F,G7 G")},
 D(tri=Bass([(x/2,0 if x%2==0 else 12,.4,6 if x%4==0 else -4) for x in range(8)],36,78),dr=Dr(chip),arp=Arp([0,1,2,3,4,3,2,1]*2,.25,60,72,46,.2),pad=Pad(55,74,46),gl=Bell([(0,84),(4,91)],50)),
 [('A','sq','tri dr'),('A','sq sq2:-12:64','tri dr arp'),('B','sq','tri dr arp pad'),('A','sq2:0:84 sq:-12:60','tri arp'),('A','sq sq2:-12:66','tri dr arp gl'),('B','sq2 sq:-12:60:s','tri dr arp pad'),('B','sq sq2:12:44:s','tri dr arp pad'),('A','sq sq2:-12:68 gl:0:50:s','tri dr arp pad')],('C G','tri arp dr'),.8,lufs=-18)
T['fair']=lambda:song('fair',156,3,D(cal=(82,0,-.1,.3,D(hi=6000)),acc=(21,-3,.25,.3),gl=(9,-6,.4,.4),org=(20,-7,-.35,.3),tuba=(58,-5,0,.15),dr=(0,-10,0,.25,DRUM()),piz=(45,-8,.3,.25),pic=(72,-5,.3,.35)),
 {'A':("D5:1 B5:1 B5:1|G5:1 A5:1 E5:1|D5:1 G5:1 B5:1|A5:3|D5:1 C6:1 C6:1|A5:1 B5:1 F#5:1|A5:1 F#5:1 D5:1|G5:3","G C G D D7 D7 D7 G"),'B':("B5:2 C6:1|D6:2 B5:1|C6:1 B5:1 A5:1|E5:3|A5:2 B5:1|C6:2 A5:1|B5:1 A5:1 G5:1|D5:3","G G Am Am Am D7 G D7"),'C':("G5:.5 F#5:.5 G5:1 A5:1|B5:2 G5:1|E5:.5 D#5:.5 E5:1 F#5:1|G5:2 E5:1|C6:1 B5:1 A5:1|G5:1 E5:1 C5:1|D5:1 E5:1 F#5:1|G5:3","G G Em Em Am C D7 G")},
 D(tuba=Bass([(0,0,.8,6)],29,82),org=Stab([1,2],58,74,54,.35),piz=Stab([1,2],57,72,52),dr=Dr(waltz),gl=Bell([(0,91),(2,86),(4,91),(6,86)],54)),
 [('A','cal','tuba org'),('A','cal gl:12:50:s','tuba org dr'),('B','acc','tuba org dr piz'),('C','pic:12:76 cal:0:56:s','tuba org dr'),('A','cal acc:-12:66','tuba org dr gl'),('B','cal','tuba org dr piz'),('C','acc pic:12:58:s','tuba org dr gl'),('A','pic:12:80 cal:0:78','tuba org dr piz'),('C','cal','tuba org dr gl'),('A','cal acc:0:72 pic:12:66','tuba org dr gl piz')],('G D7 G D7','tuba org'),1.7)
T['love']=lambda:song('love',72,4,D(pno=(0,0,-.05,.35),vc=(42,-1,-.2,.45),vn=(40,-4,.25,.5),str=(49,-8,0,.6),gtr=(24,-9,.4,.3),bass=(32,-9,0,.12),harp=(46,-11,-.4,.5)),
 {'A':("F#5:1.5 E5:.5 D5:1 A4:1|B4:1 D5:1 F#5:2|E5:1.5 D5:.5 B4:1 D5:1|A4:3 r:1|F#5:1.5 G5:.5 A5:1 F#5:1|E5:1 D5:1 B4:2|G4:1 B4:1 E5:1 C#5:1|D5:3 r:1","D Bm7 Em7 A D Em7 Em7,A7 D"),'B':("A5:2 F#5:1 D5:1|G5:2 F#5:.5 E5:.5 D5:1|E5:1.5 F#5:.5 G5:1 E5:1|F#5:3 r:1|B5:2 A5:1 F#5:1|G5:1.5 F#5:.5 E5:1 B4:1|C#5:1 E5:1 G5:1 F#5:1|E5:3 r:1","D GM7 Em7 D Bm7 Em7 A7 A")},
 D(pno=Arp([0,1,2,3,4,3,2,1],.5,45,64,50,1.8),str=Pad(54,74,52),gtr=Arp([0,2,3,4,3,2,3,2],.5,50,66,50,1.4),bass=Bass(B2(1.9),33,70),harp=Arp([None,None,None,None,3,4,5,6],.5,57,74,46,1.5)),
 [('A','pno','pno bass'),('B','vc:-12','pno bass str'),('A','pno vn:0:62:s','pno gtr bass str'),('B','vn vc:-12:68','pno gtr bass str harp')],('D GM7','pno'),2.4)
T['aurora']=lambda:song('aurora',64,4,D(choir=(52,-1,0,.7),vn=(49,-4,.2,.6),harp=(46,-5,-.4,.5),cel=(8,-6,.4,.7),pad=(94,-7,0,.6),pad2=(91,-9,0,.6),bass=(43,-12,0,.3),ep=(5,-3,-.1,.6)),
 {'A':("E5:3 C#5:1|A4:3 B4:1|C#5:3 E5:1|F#5:4|E5:2 A5:2|G#5:3 F#5:1|E5:2 B4:2|C#5:4","AM7 F#m7 AM7 DM7 AM7 E E A"),'B':("A5:3 G#5:1|F#5:2 E5:2|D5:2 F#5:2|E5:4|F#5:3 G#5:1|A5:2 C#6:2|B5:2 G#5:2|A5:4","F#m7 DM7 Bm7 E DM7 F#m7 E Aadd9")},
 D(harp=Arp([0,1,2,3,4,5,6,7,6,5,4,3,4,3,2,1],.25,52,69,44,2),pad=Pad(52,71,54),pad2=Pad(57,76,48),bass=Bass([(0,0,3.8,0)],33,60),cel=Arp([None,None,6,None,None,7,None,5],.5,64,80,42,2.4)),
 [('A','ep','harp pad bass'),('B','choir','harp pad pad2 bass cel'),('A','vn ep:12:48:s','harp pad pad2 bass')],('Aadd9 DM7 F#m7 E','pad cel'),3.4,fx=[nz('wind',.4)])
if __name__=='__main__':
    if sys.argv[1]=='check':
        class N(Song):
            def render(s,*a,**k): print(s.n,round(s.beats*60/s.bpm,1),end='  ')
        Song=N
        for k in T: T[k]()
        print(); [print(*b) for b in BAD]
    else: 
        for k in sys.argv[1:]: T[k]()

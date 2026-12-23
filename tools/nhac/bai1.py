from soan import *
import sys
def rep(s,k,m,starts,**kw):
    for a in starts: s.play(k,m,at=a,**kw)
def pad(s,k,chs,at,L,lo,hi,v=58,prev=None):
    for i,c in enumerate(chs):
        prev=voice(c,lo,hi,prev)
        for p in prev: s.note(k,at+i*L,p,L*1.02,v+(4 if i%2==0 else 0))
    return prev
def bass(s,k,chs,at,L,pat,v=78,lo=33):
    for i,c in enumerate(chs):
        r,_=ch(c); b=lo+(r-lo)%12
        for a,iv,d,w in pat: s.note(k,at+i*L+a,b+iv,d,v+w)
def arp(s,k,chs,at,L,idx,step,lo,hi,v=62,d=1.2):
    prev=None
    for i,c in enumerate(chs):
        prev=voice(c,lo,hi,prev); q=prev+[p+12 for p in prev]
        for j,x in enumerate(idx): 
            if x is not None and j*step<L: s.note(k,at+i*L+j*step,q[x%len(q)],d,v+(6 if j==0 else 0))
def drums(s,k,at,bars,L,pat):
    for b in range(bars):
        for a,n,v in pat(b,s.r) if callable(pat) else pat: s.note(k,at+b*L+a,n,.2,v)
def tet():
    s=Song('tet',116,4*50,7)
    s.track('koto',107,1.15,-.25,.22,lo=150); s.track('dul',15,.5,.4,.3,lo=250); s.track('flute',73,.8,.2,.4,lo=250); s.track('str',48,.5,0,.4,lo=160,hi=7000)
    s.track('bass',32,.95,0,.08,hi=2600); s.track('taiko',116,.55,-.1,.3); s.track('perc',0,.5,.15,.3,drum=True,lo=200); s.track('piz',45,.6,-.45,.3); s.track('bell',14,.22,.5,.5)
    A,_=mel("D5:.5 E5:.5 G5:1^ E5:.5 D5:.5 B4:1 | A4:.5 B4:.5 D5:1^ B4:.5 A4:.5 G4:1 | E4:.5 G4:.5 A4:.5 B4:.5 D5:1v B4:1 | A4:2~v r:.5 B4:.5 D5:1 | E5:.5 G5:.5 A5:1^ G5:.5 E5:.5 D5:1 | B4:.5 D5:.5 E5:1^ D5:.5 B4:.5 A4:1 | G4:.5 A4:.5 B4:.5 D5:.5 E5:.5 D5:.5 B4:.5 A4:.5 | G4:3v r:1")
    A2,_=mel("D5:.5 E5:.5 G5:.5 A5:.5 G5:.5 E5:.5 D5:.5 B4:.5 | A4:.5 B4:.5 D5:.5 E5:.5 D5:.5 B4:.5 G4:1 | E4:.5 G4:.5 A4:.5 B4:.5 D5:.5 E5:.5 G5:1~ | A5:2v G5:.5 E5:.5 D5:1 | E5:.5 G5:.5 A5:1^ B5:.5 A5:.5 G5:1 | E5:.5 D5:.5 E5:.5 G5:.5 E5:.5 D5:.5 B4:1 | A4:.5 B4:.5 D5:.5 E5:.5 G5:.5 E5:.5 D5:.5 E5:.5 | G5:3~v r:1")
    B,_=mel("G5:1.5~ E5:.5 D5:2v | E5:1 G5:.5 A5:.5 B5:2~v | A5:1 G5:.5 E5:.5 G5:1 D5:1 | E5:3v r:1 | A5:1.5^ B5:.5 A5:1 G5:1 | E5:.5 G5:.5 E5:.5 D5:.5 B4:2v | A4:1 B4:.5 D5:.5 E5:1 G5:1~ | D5:3v r:1")
    CA='G Em C D C G Em G'.split(); CB='Em G Am C D Em C D'.split()
    def groove(b,r):
        p=[(0,76,70),(1.5,77,48),(2,76,62),(3,77,54),(3.5,77,44)]; p+=[(x+.5,70,34) for x in range(4)]+[(x,70,46) for x in range(4)]
        if b%4==3: p+=[(3,76,60),(3.25,76,64),(3.5,76,72),(3.75,76,80)]
        if b%8==0: p+=[(0,49,58)]
        return p
    def tk(b,r): return [(0,45,88),(1.5,45,58),(2,45,76)]+([(3,50,66),(3.25,50,70),(3.5,45,80)] if b%4==3 else [(3.5,50,50)])
    drums(s,'taiko',0,2,4,lambda b,r:[(0,45,92),(1,45,70),(2,45,84),(2.5,50,62),(3,50,74),(3.25,50,66),(3.5,45,86)]); drums(s,'perc',0,2,4,[(0,49,64),(0,52,40),(2,76,60),(3,76,60),(3.5,76,70)])
    b=8; 
    for i,(m,c,full) in enumerate(((A,CA,0),(A2,CA,1),(B,CB,2),(A2,CA,3),(B,CB,2),(A,CA,3))):
        at=b+i*32
        if full==2: s.play('flute',m,82,at); arp(s,'koto',c,at,4,[0,2,3,4,5,4,3,2],.5,55,72,60)
        else:
            s.play('koto',m,92,at)
            if full: s.play('dul',m,62,at,tr=0)
            if full==3: s.play('flute',m,66,at,tr=12 if i==5 else 0)
        if full: pad(s,'str',c,at,4,55,74,56+4*(full==3)); drums(s,'perc',at,8,4,groove); drums(s,'taiko',at,8,4,tk)
        else: drums(s,'perc',at,8,4,lambda b,r:[(0,76,50),(2,76,44),(3,77,40)])
        bass(s,'bass',c,at,4,[(0,0,1.4,6),(1.5,7,.45,-8),(2,0,.9,0),(3,7,.9,-4)])
        for j,x in enumerate(c):
            v=voice(x,55,70)
            for q in (.5,1.5,2.5,3.5): [s.note('piz',at+j*4+q,p,.3,52) for p in v[:3]]
        s.note('bell',at,79,2,60); s.note('bell',at+16,86,2,46)
    e=b+6*32-0
    s.render(1.5,out=sys.argv[2] if len(sys.argv)>2 else None)
def moon():
    s=Song('moon',70,4*36,3)
    s.track('koto',107,1.0,-.3,.35,lo=130); s.track('shaku',77,.75,.25,.6,lo=200,hi=8000); s.track('harp',46,.7,.35,.4); s.track('str',49,.62,0,.55,lo=120,hi=5000); s.track('bass',32,.7,0,.15,hi=1800); s.track('cel',8,.3,.5,.6); s.track('vc',42,.5,-.2,.45,hi=5000)
    A,_=mel("A4:1.5 B4:.5 D5:2v | B4:1 A4:.5 F#4:.5 E4:2v | F#4:1 A4:1 B4:.5 A4:.5 F#4:1 | E4:3~v r:1 | D5:1.5 E5:.5 F#5:2v | E5:1 D5:.5 B4:.5 A4:2v | B4:1 D5:.5 B4:.5 A4:1 F#4:.5 E4:.5 | D4:3v r:1")
    B,_=mel("F#5:2~v E5:1 D5:1 | B4:1 D5:1 E5:2v | F#5:1 A5:1 F#5:.5 E5:.5 D5:1 | E5:3.5v r:.5 | B5:1.5~ A5:.5 F#5:2v | E5:1 F#5:.5 E5:.5 D5:1 B4:1 | A4:1 B4:.5 D5:.5 E5:1 F#5:.5 E5:.5 | D5:3.5v r:.5")
    CA='Dadd9 Asus4 Bm7 A Gadd9 D Em7 Dadd9'.split(); CB='Bm7 GM7 D Asus4 GM7 Em7 A Dadd9'.split()
    arp(s,'harp','Dadd9 GM7 Bm7 Asus4'.split(),0,4,[0,1,2,3,4,5,6,5],.5,50,66,50,2.4); pad(s,'str','Dadd9 GM7 Bm7 Asus4'.split(),0,4,50,69,44); s.play('cel',mel("r:2 A5:.5 B5:.5 D6:1 r:4 r:2 F#5:.5 A5:.5 B5:1")[0],50)
    for i,(m,c,k) in enumerate(((A,CA,'koto'),(B,CB,'shaku'),(A,CA,'both'),(B,CB,'both2'))):
        at=16+i*32
        if k in('koto','both'): s.play('koto',m,88,at)
        if k=='both': s.play('shaku',[(a,p,d,f) for a,p,d,f in m if d>=1],64,at,tr=12)
        if k in('shaku','both2'): s.play('shaku',m,80,at)
        if k=='both2': s.play('koto',m,70,at,tr=-12)
        arp(s,'harp',c,at,4,[0,2,3,4,5,4,3,2],.5,50,67,46+3*(i>1),2.2); pad(s,'str',c,at,4,50,71,48+5*i); bass(s,'bass',c,at,4,[(0,0,3.4,0),(3,7,.9,-16)],66)
        if i>=2: bass(s,'vc',c,at,4,[(0,0,3.9,-6)],62,lo=45)
        for j in (3,7): s.play('cel',mel("r:1.5 A5:.5 B5:.5 D6:.5 F#6:1")[0],46,at+j*4)
    s.fx.append(noise('night',.8)); s.render(2.6,out=sys.argv[2] if len(sys.argv)>2 else None)
def rain():
    s=Song('rain',74,4*36,5)
    s.track('ep',4,.8,-.15,.25,lo=120,hi=4200); s.track('pno',0,.85,.18,.4,lo=150,hi=6500); s.track('bass',32,1.0,0,.05,hi=1500); s.track('dr',40,.75,0,.12,drum=True,hi=9000,human=.008); s.track('pad',89,.28,0,.5,lo=200,hi=3000); s.track('gtr',26,.45,.45,.3,lo=200,hi=4500); s.track('vib',11,.35,-.4,.5)
    M,_=mel("E5:1.5 G5:.5 E5:1 D5:1 | B4:2.5 r:.5 D5:.5 E5:.5 | C5:1.5 A4:.5 C5:1 D5:1 | E5:3 r:1 | A5:1.5 G5:.5 E5:1 C5:1 | D5:.5 B4:.5 G#4:1 B4:2 | C5:1 B4:.5 A4:.5 E4:2 | G4:3 r:1")
    M2,_=mel("r:.5 E5:.5 G5:.5 A5:.5 C6:1 A5:1 | G5:1.5 E5:.5 B4:2 | r:.5 A4:.5 C5:.5 E5:.5 F5:1 E5:1 | D5:1 C5:.5 G4:.5 E4:2 | r:.5 C5:.5 E5:.5 A5:.5 G5:1 E5:1 | E5:.5 D5:.5 B4:1 G#4:1 E4:1 | A4:1 C5:.5 E5:.5 B4:2 | C5:3 r:1")
    C='FM9 Em7 Dm9 CM9 FM9 E7 Am9 C9'.split(); sw=.09
    def dr(b,r):
        p=[(0,36,86),(2.5+sw,36,62),(1,38,60),(3,38,64)]+[(x+(sw+.02 if x%1 else 0),42,44 if x%1 else 34) for x in np.arange(0,4,.5)]
        if b%4==1: p+=[(1.75,36,46)]
        if b%4==3: p+=[(3.5+sw,38,30),(3.5+sw,46,34)]
        return p
    def comp(at,v=56):
        pr=None
        for i,c in enumerate(C):
            pr=voice(c,52,71,pr); 
            for a,d,w in ((0,1.6,4),(1.5+sw,.5,-10),(2.5+sw,1.4,-3)):
                for j,p in enumerate(pr): s.note('ep',at+i*4+a+j*.018,p,d,v+w)
    pad(s,'pad',C[:4],0,4,55,74,50); pr=None
    for i,c in enumerate(C[:4]):
        pr=voice(c,52,71,pr); [s.note('ep',i*4+j*.05,p,3.8,54) for j,p in enumerate(pr)]
    drums(s,'dr',8,2,4,lambda b,r:[(x+(sw if x%1 else 0),42,36) for x in np.arange(0,4,.5)])
    for i,m in enumerate((M,M2,M,M2)):
        at=16+32*i; comp(at); drums(s,'dr',at,8,4,dr); pad(s,'pad',C,at,4,55,76,46+4*(i>1)); bass(s,'bass',C,at,4,[(0,0,1.9,4),(2.5+sw,0,.45,-14),(3,7,.9,-6)],80,lo=29)
        s.play('pno' if i!=1 else 'vib',m,70 if i!=1 else 78,at); 
        if i==3: s.play('vib',[(a,p,d,f) for a,p,d,f in M2 if a%2<.01],58,at,tr=12)
        if i>=2: arp(s,'gtr',C,at,4,[None,None,3,None,4,None,2,None],.5,55,72,50,.8)
    s.fx.append(noise('rain',.55)); s.render(1.3,bright=5000,out=sys.argv[2] if len(sys.argv)>2 else None,lufs=-18)
def fairy():
    s=Song('fairy',104,3*68,9)
    s.track('box',10,.9,-.15,.45,lo=250); s.track('cel',8,.6,.35,.5); s.track('harp',46,.75,-.4,.4); s.track('str',48,.6,.1,.5,lo=120,hi=7000); s.track('flute',73,.6,.25,.5); s.track('piz',45,.6,.45,.3); s.track('bass',43,.6,-.05,.2,hi=2500); s.track('gl',9,.22,.5,.6); s.track('horn',60,.4,-.35,.5)
    A,_=mel("G5:1 E5:1 C5:1 | D5:1 B4:1 G4:1 | E5:1.5 F5:.5 G5:1 | D5:3 | A5:1 G5:1 E5:1 | F5:1 E5:1 C5:1 | D5:1 E5:.5 D5:.5 B4:1 | C5:3")
    A2,_=mel("G5:.5 A5:.5 G5:1 E5:1 | D5:.5 E5:.5 D5:1 B4:1 | C5:.5 D5:.5 E5:.5 F5:.5 G5:.5 A5:.5 | B5:3 | C6:1 A5:1 G5:1 | F5:.5 G5:.5 E5:1 C5:1 | D5:1 G5:.5 F5:.5 D5:1 | C5:3")
    B,_=mel("E5:2 A5:1 | G5:2 E5:1 | F5:1 G5:1 A5:1 | G5:3 | C6:2 B5:1 | A5:1 G5:1 E5:1 | F5:1 D5:1 B4:1 | E5:3")
    CA='C G Am G F Dm7 G7 C'.split(); CB='Am Em F C F C G7 C'.split()
    arp(s,'harp','C F C G7'.split(),0,3,[0,1,2,3,4,5],.5,48,64,56,1.6); pad(s,'str','C F C G7'.split(),0,3,55,74,44)
    for i,(m,c,k) in enumerate(((A,CA,0),(A2,CA,1),(B,CB,2),(A2,CA,3),(A,CA,1),(B,CB,2),(A2,CA,3),(A,CA,0))):
        at=12+i*24
        if k!=2: s.play('box',m,84,at)
        if k in(1,3): s.play('cel',[(a,p,d,f) for a,p,d,f in m if a%3<.01 or d>=1.5],58,at,tr=12)
        if k==2: s.play('flute',m,78,at); arp(s,'cel',c,at,3,[None,3,4,5,4,3],.5,60,76,46,.8)
        if k==3: s.play('flute',m,66,at); pad(s,'horn',c,at,3,50,67,46)
        arp(s,'harp',c,at,3,[0,1,2,3,2,1] if k!=3 else [0,2,3,5,3,2],.5,48,64,54,1.5)
        if k: 
            pad(s,'str',c,at,3,55,76,46+5*k); bass(s,'bass',c,at,3,[(0,0,1.6,0)],72,lo=36)
            for j,x in enumerate(c):
                for q in (1,2): [s.note('piz',at+j*3+q,p,.3,50) for p in voice(x,57,72)[:3]]
        if k: s.note('gl',at,84,2,52); s.note('gl',at+12,91,2,44)
    s.render(2.2,out=sys.argv[2] if len(sys.argv)>2 else None)
if __name__=='__main__': globals()[sys.argv[1]]()

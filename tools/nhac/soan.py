"""Soạn nhạc nền: nốt -> MIDI từng bè -> fluidsynth (FluidR3 GM, giấy phép MIT) -> trộn (vang tích chập, EQ, nén nhẹ) -> vòng lặp liền tiếng."""
import re,subprocess,os,random,numpy as np,mido
from scipy import signal
SR=44100; SF=os.environ.get('SF2','/usr/share/sounds/sf2/FluidR3_GM.sf2'); W=os.environ.get('NHAC_TMP','w')
ST=dict(C=0,D=2,E=4,F=5,G=7,A=9,B=11)
def pn(n):
    m=re.match(r'([A-G])([#b]?)(-?\d)$',n); return ST[m[1]]+(1 if m[2]=='#' else -1 if m[2]=='b' else 0)+12*(int(m[3])+1)
def mel(s,at=0,tr=0):
    """'G4:1 A4:.5 r:1 | ...' -> [(phách, cao độ, dài, kiểu)]; hậu tố: ~ luyến từ dưới lên, ^ nhấn mạnh, v rung"""
    out=[]
    for t in s.replace('|',' ').split():
        n,d=t.split(':'); f=''.join(c for c in d if c in '~^v'); d=float(re.sub('[~^v]','',d) or 1)
        if n!='r': out+= [(at,pn(x)+tr,d,f) for x in n.split('+')]
        at+=d
    return out,at
CH={'':[0,4,7],'m':[0,3,7],'7':[0,4,7,10],'m7':[0,3,7,10],'M7':[0,4,7,11],'sus4':[0,5,7],'sus2':[0,2,7],'9':[0,4,7,10,14],'m9':[0,3,7,10,14],'M9':[0,4,7,11,14],'6':[0,4,7,9],'dim':[0,3,6],'add9':[0,4,7,14],'5':[0,7],'m6':[0,3,7,9],'aug':[0,4,8]}
def ch(c):
    m=re.match(r'([A-G][#b]?)(.*)$',c); r=pn(m[1]+'0')%12; return r,[r+x for x in CH[m[2]]]
def voice(c,lo,hi,prev=None):
    r,t=ch(c); best=None
    pcs=[x%12 for x in t]
    import itertools
    opts=[[p for p in range(lo,hi+1) if p%12==q] for q in pcs]
    for v in itertools.product(*opts):
        v=sorted(set(v)); 
        if len(v)<len(pcs): continue
        k=sum(min(abs(x-y) for y in prev) for x in v) if prev else abs(np.mean(v)-(lo+hi)/2)
        k+=.6*max(0,v[-1]-v[0]-14)
        if best is None or k<best[0]: best=(k,v)
    return best[1] if best else [x for o in opts for x in o[:1]]
AIR={'rain':.25}
LV={'tet':dict(koto=0,flute=-1.5,dul=-7,str=-10,bass=-6,taiko=-7,perc=-10,piz=-12,bell=-17),
 'moon':dict(koto=0,shaku=-2,harp=-8,str=-8.5,vc=-10,bass=-9,cel=-15),
 'rain':dict(pno=0,vib=-3,ep=-5,bass=-4.5,dr=-7,pad=-14,gtr=-12),
 'fairy':dict(box=0,flute=-2.5,cel=-8,harp=-8,str=-8,bass=-9,piz=-11,horn=-10,gl=-19)}
class Song:
    def __init__(s,name,bpm,beats,seed=1): s.n=name;s.bpm=bpm;s.beats=beats;s.tr={};s.r=random.Random(seed);s.np=np.random.RandomState(seed);s.fx=[]
    def track(s,k,prog,gain=1,pan=0,rev=.25,lo=0,hi=0,drum=False,human=.012,bank=0): s.tr[k]=dict(prog=prog,gain=gain,pan=pan,rev=rev,lo=lo,hi=hi,drum=drum,human=human,ev=[],bank=bank)
    def note(s,k,at,p,d,v=80,f=''): s.tr[k]['ev'].append((at,p,d,v,f))
    def play(s,k,notes,v=84,at=0,tr=0,leg=.95,sw=0,shape=True):
        L=[n for n in notes]
        for i,(a,p,d,f) in enumerate(L):
            w=v+(8 if a%4<.01 else 3 if a%2<.01 else -4 if a%1>.01 else 0)
            if shape: w+=7*np.sin(np.pi*((a%16)/16))-2
            s.note(k,at+a,p+tr,d*leg,w,f)
    def midi(s,k):
        t=s.tr[k]; m=mido.MidiFile(ticks_per_beat=960); tk=mido.MidiTrack(); m.tracks.append(tk); c=9 if t['drum'] else 0
        ev=[(0,0,mido.MetaMessage('set_tempo',tempo=int(60e6/s.bpm))),(0,1,mido.Message('program_change',channel=c,program=t['prog']))]
        for x,y in ((101,0),(100,0),(6,2),(38,0)): ev.append((0,1,mido.Message('control_change',channel=c,control=x,value=y)))
        bps=s.bpm/60
        for a,p,d,v,f in sorted(t['ev']):
            j=s.r.gauss(0,t['human'])*bps; at=max(0,a+j); v=int(max(8,min(124,v+s.r.gauss(0,4)))); T=lambda b:int(max(0,b)*960)
            if '^' in f: v=min(124,v+14)
            if '~' in f:                                             # luyến: vuốt cao độ từ dưới lên
                for i in range(9): ev.append((T(at+i*.022*bps),2,mido.Message('pitchwheel',channel=c,pitch=int(-8191*(1-i/8)**1.5))))
            elif t.get('bend'): ev.append((T(at)-1 if at>0 else 0,2,mido.Message('pitchwheel',channel=c,pitch=0)))
            if 'v' in f:                                             # rung kiểu nhấn dây
                n=int(max(1,(d/bps-.18)*50))
                for i in range(n): q=i/50; ev.append((T(at+(.18+q)*bps),2,mido.Message('pitchwheel',channel=c,pitch=int(1500*min(1,q*2.5)*np.sin(2*np.pi*5.4*q)))))
                ev.append((T(at+d),2,mido.Message('pitchwheel',channel=c,pitch=0)))
            if '~' in f or 'v' in f: t['bend']=1
            ev.append((T(at),3,mido.Message('note_on',channel=c,note=int(p),velocity=v))); ev.append((T(at+max(.05,d)),0,mido.Message('note_off',channel=c,note=int(p),velocity=0)))
        ev.sort(key=lambda e:(e[0],e[1])); last=0
        for a,_,x in ev: x.time=a-last; last=a; tk.append(x)
        f=f'{W}/{s.n}-{k}'; m.save(f+'.mid')
        subprocess.run(['fluidsynth','-ni','-q','-r',str(SR),'-g','.6','-R','0','-C','0','-F',f+'.wav',SF,f+'.mid'],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        from scipy.io import wavfile
        return wavfile.read(f+'.wav')[1].astype(np.float32)/32768
    def render(s,room=1.8,tail=6,bright=6500,wet=1,out=None,lufs=-17):
        from concurrent.futures import ThreadPoolExecutor
        N=int(s.beats*60/s.bpm*SR); M=N+tail*SR; dry=np.zeros((M,2),np.float32); send=np.zeros((M,2),np.float32)
        with ThreadPoolExecutor(4) as ex: Y=dict(zip(s.tr,ex.map(s.midi,s.tr)))
        for k,t in s.tr.items():
            w=Y[k][:M]; w=np.pad(w,((0,M-len(w)),(0,0)))
            if t['lo']: w=signal.sosfilt(signal.butter(2,t['lo'],'hp',fs=SR,output='sos'),w,axis=0)
            if t['hi']: w=signal.sosfilt(signal.butter(2,t['hi'],'lp',fs=SR,output='sos'),w,axis=0)
            import pyloudnorm as pl; l=pl.Meter(SR).integrated_loudness(w); t['gain']=10**((-26+LV[s.n][k]-l)/20) if l>-90 else 0
            a=(t['pan']+1)*np.pi/4; g=np.array([np.cos(a),np.sin(a)])*np.sqrt(2)*t['gain']; w=w*g
            dry+=w.astype(np.float32); send+=(w*t['rev']).astype(np.float32)
        for f in s.fx: x,g,rv=f(M,s); dry+=x*g; send+=x*g*rv
        n=int(room*1.6*SR); T=np.arange(n)/SR; ir=s.np.randn(n,2)*np.exp(-6.9*T/room)[:,None]; ir[:int(.018*SR)]=0
        for dl,g in ((.013,.5),(.021,.42),(.029,.36),(.041,.3)): ir[int(dl*SR),0]+=g*9; ir[int((dl+.004)*SR),1]+=g*9
        ir=signal.sosfilt(signal.butter(1,[180,bright],'bp',fs=SR,output='sos'),ir,axis=0); ir/=np.sqrt((ir**2).sum(0))
        x=dry+wet*np.stack([signal.fftconvolve(send[:,c],ir[:,c])[:M] for c in (0,1)],1)
        x=signal.sosfilt(signal.butter(2,32,'hp',fs=SR,output='sos'),x,axis=0)
        o=x[:N].copy(); o[:M-N]+=x[N:]                                # phần ngân gối lên đầu: lặp liền tiếng
        hi=signal.sosfilt(signal.butter(1,4500,'hp',fs=SR,output='sos'),o,axis=0); o=o+hi*AIR.get(s.n,.5)          # thêm độ trong
        # nén nhẹ + chặn đỉnh
        e=np.sqrt(signal.sosfiltfilt(signal.butter(1,4,'lp',fs=SR,output='sos'),(o**2).mean(1)).clip(1e-9)); r=np.median(e[e>1e-4]); g=np.minimum(1,(e/(r*1.4)).clip(1e-6)**-.35); o*=g[:,None]
        import pyloudnorm as pl
        o*=10**((lufs-pl.Meter(SR).integrated_loudness(o))/20); o=np.where(abs(o)>.75,np.sign(o)*(.75+.23*np.tanh((abs(o)-.75)/.23)),o)
        from scipy.io import wavfile
        wavfile.write(out or f'{s.n}.wav',SR,(o*32767).clip(-32767,32767).astype('<i2')); print(s.n,round(N/SR,1),'giây, đỉnh',round(float(abs(o).max()),2),flush=True)
REL=dict(sea=-11,rain=-9,wind=-15,bird=-15,crowd=-15,night=-17)      # tiếng nền so với giai điệu (dB)
def level(x,kind,lvl):
    import pyloudnorm as pl; return (x*lvl*10**((-26+REL[kind]-pl.Meter(SR).integrated_loudness(x))/20)).astype(np.float32)
def noise(kind='rain',lvl=1):
    def f(M,s):
        w=s.np.randn(M,2)
        if kind=='rain':
            x=signal.sosfilt(signal.butter(2,[700,7000],'bp',fs=SR,output='sos'),w,axis=0)*.035
            for _ in range(int(M/SR*26)):
                i=s.np.randint(0,M-3000); f0=s.np.uniform(1400,4200); n=int(s.np.uniform(300,1400)); q=np.arange(n)/SR; d=np.sin(2*np.pi*(f0*q+f0*6*q*q))*np.exp(-q*SR/n*5)*s.np.uniform(.004,.03); p=s.np.uniform(.15,.85); x[i:i+n,0]+=d*(1-p); x[i:i+n,1]+=d*p
        elif kind=='sea':
            T=np.arange(M)/SR; a=(.5+.5*np.sin(2*np.pi*T/9.5))**2.2; b=(.5+.5*np.sin(2*np.pi*T/9.5-.7))**2.2
            x=signal.sosfilt(signal.butter(1,[150,2600],'bp',fs=SR,output='sos'),w,axis=0)*np.stack([a,b],1)*.16
        elif kind=='night':
            T=np.arange(M)/SR; x=np.zeros((M,2))
            for f0,p,per,ph in ((4300,.2,1.9,.1),(4750,.8,2.6,1.),(3900,.5,3.7,2.2)):
                g=(np.sin(2*np.pi*31*T)>0)*((T+ph)%per<.55)*.012; c=signal.sosfiltfilt(signal.butter(1,60,'lp',fs=SR,output='sos'),g)*np.sin(2*np.pi*f0*T); x[:,0]+=c*(1-p); x[:,1]+=c*p
            x+=signal.sosfilt(signal.butter(1,[200,900],'bp',fs=SR,output='sos'),w,axis=0)*.01
        n=2*SR; k=np.linspace(0,1,n)[:,None]; return level(x,kind,lvl),1,.1
    return f

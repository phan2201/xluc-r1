"""Loa giả để xem / thử giao diện: python3 tools/ui_mock.py <hình nền> <cổng>"""
import http.server, json, sys, time, datetime
import os
ROOT=os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
HTML=ROOT+'/web/index.html'; THEME=sys.argv[1]; PORT=int(sys.argv[2]); GLASS=sys.argv[3] if len(sys.argv)>3 else 'liquid'
import re
def dv(i,kind,name,brand,model,state='',local='',on=True,title='',via=()): return dict(key='AA:BB:CC:00:00:%02X'%i,ip='192.168.1.%d'%(20+i),mac='AA:BB:CC:00:00:%02X'%i,title=title or name,label='',name=name,kind=kind,brand=brand,model=model,state=state,local=local,on=on,smart=kind not in('router','phone','pc','other'),seen=int(time.time()*1000)-(0 if on else 9e6),via=list(via))
DV={'t':time.time()}
GAS=[]
KEY=[sys.argv[4] if len(sys.argv)>4 else 'trial']
LAB=[os.environ.get('LAB')=='1']
FT=[0,0]
def ctl(d,**k): d.update(can=True,ctl=dict(dict(on=True,bright=-1,temp=-1,rgb='',cb=False,cc=False,ct=False),**k))
DVL=[dv(1,'light','Đèn phòng khách','Yeelight','color4','bật 80%','open',via=['Yeelight']),dv(2,'light','','WiZ','ESP01_SHRGB1C_31','tắt','open',title='Đèn WiZ',via=['WiZ']),dv(3,'plug','Ổ cắm quạt','TP-Link','HS100(EU)','bật','open',via=['TP-Link Kasa']),dv(4,'camera','HIKVISION DS-2CD1021G0E-I','HIKVISION','DS-2CD1021G0E-I','','key',via=['ONVIF']),
 dv(5,'tv','TV Samsung phòng ngủ','Samsung','UA55AU7700','','',via=['AirPlay','UPnP']),dv(6,'smart','','Tuya','Tuya 3.3','','key',title='Thiết bị Tuya / Smart Life',via=['Tuya']),dv(7,'clean','','Xiaomi','rockrobo.vacuum.v1','','key',False,title='Robot hút bụi Xiaomi',via=['Xiaomi']),dv(8,'router','','Viettel','',title='Cục phát WiFi Viettel'),dv(9,'phone','iPhone của Lan','Apple','')]
ctl(DVL[0],bright=80,temp=4000,cb=True,cc=True,ct=True); ctl(DVL[1],on=False,bright=50,temp=2700,cb=True,cc=True,ct=True); ctl(DVL[2]); DVL[5].update(tuya=True,hasKey=False)
DVL.append(dv(10,'plug','Công tắc bếp','Tuya','2 gang','bật 1/2','key',via=['Tuya'])); DVL[-1].update(tuya=True,hasKey=True); ctl(DVL[-1],ch=[True,False])
def dset(d,b):
    c=d['ctl']; 
    if 'on' in b:
        if 'ch' in b: c['ch'][b['ch']]=b['on']; c['on']=any(c['ch'])
        else: c['on']=b['on']; c.get('ch') and c.update(ch=[b['on']]*len(c['ch']))
    else: c['on']=True
    if 'bright' in b: c['bright']=b['bright']
    if 'rgb' in b: c.update(rgb=b['rgb'],temp=-1)
    if 'temp' in b: c.update(temp=b['temp'],rgb='')
    d['state']='tắt' if not c['on'] else 'bật'+(' %d%%'%c['bright'] if c['cb'] else ' %d/%d'%(sum(c['ch']),len(c['ch'])) if c.get('ch') else '')
CUR=['2.17',44,'']; GOT=[]
A=open(ROOT+'/src/vn/r1/troly/Ambient.java',encoding='utf-8').read()
def arr(n): b=A[A.index(n+' = {'):]; b=b[:b.index('};')]; return re.findall(r'"([^"]*)"',b)
C=open(ROOT+'/src/vn/r1/troly/Cfg.java',encoding='utf-8').read()
cfg=dict(re.findall(r'\{"(\w+)",\s*"([^"]*)"',C)); cfg.update(bgTheme=THEME,uiGlass=GLASS,uiAccent='violet',uiStyle=os.environ.get('STYLE',''),wakeMode='true',alarmBtn='stop',sleepMine='Mưa của tôi|rain:60,cat:30')
now=int(time.time()*1000)
T=[dict(id=1,kind='alarm',at=now+7*3600000,days=31,daily=False,on=True,label='Đi làm',action='',opt={},left=7*3600000,when='6 giờ 30 sáng mai',hm=390,date=20261224,dur=0),
 dict(id=2,kind='alarm',at=now+80*3600000,days=96,daily=False,on=False,label='',action='VOV1',opt={},left=80*3600000,when='8 giờ sáng ngày 26 tháng 12',hm=480,date=20261226,dur=0),
 dict(id=5,kind='remind',at=now+3600000*3,days=127,daily=True,on=True,label='uống thuốc',action='',opt={},left=3600000*3,when='8 giờ tối',hm=1200,date=20261223,dur=0),
 dict(id=3,kind='countdown',at=now+300000,days=0,daily=False,on=True,label='luộc trứng',action='',opt={},left=300000,when='',hm=0,date=20261223,dur=600000)]
SL=dict(on=False,mode=False,mix={},left=0)
N=[dict(id=1,date=20261223,time=540,title='Họp phụ huynh',text='Mang sổ liên lạc',color='orange',repeat='',remind=True,before=[0,60]),dict(id=2,date=20261225,time=-1,title='Đi nhà thờ',text='',color='red',repeat='yearly',remind=True,before=[0]),dict(id=3,date=20261223,time=-1,title='Đóng tiền điện',text='',color='blue',repeat='monthly',remind=True,before=[0])]
SD=[dict(id='a%d'%i,name=n,sec=1.2+i/10,wake=i in(0,2),bye=i==5) for i,n in enumerate(['Một','Hai','Ba'])]
MAIL=[]; UNREAD=[2]; NEWS=[os.environ.get('NEWS','len')]
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self,*a): pass
    def send(self,b,t='application/json',code=200):
        if not isinstance(b,bytes): b=json.dumps(b).encode()
        self.send_response(code); self.send_header('Content-Type',t); self.send_header('Content-Length',str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_POST(self):
        n=int(self.headers.get('Content-Length') or 0); raw=self.rfile.read(n); self.go(raw)
    def do_GET(self): self.go(b'')
    def go(self,raw):
        p=self.path.split('?')[0]
        if p.startswith('/f/'): return self.send(open(ROOT+'/res-java/vn/r1/troly/f/'+os.path.basename(p),'rb').read(),'font/woff2')
        if p=='/': return self.send(open(HTML,'rb').read(),'text/html; charset=utf-8')
        try: b=json.loads(raw or b'{}')
        except Exception: b={}
        a=b.get('action','')
        if p=='/api/config': cfg.update({k:str(v) for k,v in b.items()}); return self.send(cfg)
        if p=='/api/devices':
            if a=='scan': DV['t']=time.time()
            if a=='rename': [d.update(label=b['name'],title=b['name'] or d['name'] or d['title']) for d in DVL if d['key']==b['key']]
            if a=='forget': DVL[:]=[d for d in DVL if d['key']!=b['key']]
            if a=='set': [dset(d,b) for d in DVL if d['key']==b['key']]
            if a=='lights': [dset(d,dict(on=b['on'])) for d in DVL if d.get('can') and d['kind']=='light']
            if a=='key' and len(b['secret'])!=16: return self.send(dict(ok=False,error='Khóa phải đúng 16 ký tự'))
            if a in('key','tuya'): [(d.update(hasKey=True,kind='light',name='Đèn sân',title='Đèn sân'),ctl(d,on=False,bright=60,cb=True)) for d in DVL if d.get('tuya') and not d['hasKey']]
            run=time.time()-DV['t']<4
            return self.send(dict(ok=True,list=DVL,scanning=run,found=int((time.time()-DV['t'])*4) if run else 0,at=int(DV['t']*1000),problem='',noKey=sum(1 for d in DVL if d.get('tuya') and not d['hasKey']),keys=3,match=1,message='Đã tắt 2 đèn.'))
        if p=='/chu': return self.send(open(ROOT+'/tools/tao-key.html',encoding='utf-8').read().replace('/*XLUC*/','window.XLUC='+json.dumps(dict(pub=os.environ.get('PUB',''),url='/gas',gs=open(ROOT+'/tools/thong-ke.gs',encoding='utf-8').read())).replace('</','<\\/')+';').encode(),'text/html; charset=utf-8')
        if p=='/gas':
            if b.get('w')!='mk': return self.send(dict(ok=False))
            n=int(time.time()*1000); GAS.extend([dict(c=b['add']['c'],n=b['add']['n'],l=0)] if 'add' in b else []); return self.send(dict(ok=True,list=GAS+[dict(c='R1-9VCR-30J8',n='',l=n-3600000,v='2.26',k='owner'),dict(c='R1-AAAA-BBBB',n='',l=n-7200000,v='2.26',k='trial'),dict(c='R1-CCCC-DDDD',n='Anh Tú',l=n-9*86400000,v='2.25.1',k='on')]))
        if p=='/api/freetest':
            if a=='start': FT[0]=time.time()
            if a in('sim','unsim'): FT[1]=30 if a=='sim' else 0
            t=time.time()-FT[0]; A=[dict(g='free',n='Trợ lý Xiaozhi',ok=True,t='Trạng thái: sẵn sàng'),dict(g='free',n='Mở nhạc YouTube',ok=False,t='Tìm được bài nhưng tải tiếp giữa bài bị từ chối (403)'),dict(g='free',n='Đài VOV1',ok=True,t='Mở được'),dict(g='lock',n='Danh sách phát',ok=True,t='Đã khóa đúng')]
            return self.send(dict(ok=True,running=t<3,at=int(FT[0]*1000),list=A[:int(t*2)+1] if FT[0] else [],sim=FT[1]))
        if p=='/api/key':
            if b.get('key'): KEY[0]='on'
            return self.send(dict(ok=True,used=True,on=KEY[0]!='off',valid=KEY[0]=='on',code='R1-7K3F-92QD',until=0,late=False,trial=KEY[0]=='trial',left=5,end=1798446000000 if KEY[0]=='trial' else 0,songs=3,max=5,contact='https://example.com/lien-he',owner=KEY[0]=='owner',report=True,sent=int(time.time()*1000)-3600000,sentErr=''))
        if p=='/api/mail':
            now=int(time.time()*1000); o=KEY[0]=='owner'; me='R1-7K3F-92QD'
            if not MAIL: MAIL.extend([dict(i=1,l=now-9e7,tu=me,den='chu',x='Loa mình mở nhạc hay bị dừng giữa bài, xem giúp mình với'),dict(i=2,l=now-8e6,tu='chu',den=me,x='Bạn cập nhật lên bản mới nhất rồi thử lại nhé'),dict(i=3,l=now-6e6,tu='chu',den='*',x='Bản 2.30 có tiếng mưa thật, mời cả nhà thử')]+([dict(i=4,l=now-9e5,tu='R1-4Q9P-0NSA',den='chu',x='Cho mình hỏi key dùng mãi thì sao?')] if o else []))
            if a=='send': MAIL.append(dict(i=len(MAIL)+1,l=now,tu='chu' if o else me,den=b.get('to') if o else 'chu',x=b['text']))
            if a=='read': UNREAD[0]=0
            return self.send(dict(ok=True,owner=o,me=me,list=MAIL,names={me:'Tú','R1-4Q9P-0NSA':'','R1-AAAA-BBBB':'Lan'} if o else {},problem=os.environ.get('MAILBAD',''),on=True))
        if p=='/api/weather':
            if a=='places': return self.send(dict(ok=True,list=[dict(n='Hà Nội',g='21.024|105.841',m=''),dict(n='Bình Dương',g='10.98|106.652',m='TP. Hồ Chí Minh'),dict(n='Đà Nẵng',g='16.068|108.221',m='')]))
            if a=='find': return self.send(dict(ok=True,list=[dict(n='Bảo Lộc',g='11.548|107.808',m='Lâm Đồng')]))
            if a=='page': return self.send(dict(ok=True,place=cfg.get('weatherCity','Hà Nội'),now=dict(t=27,feel=30,hum=84,wind=9,code=80,day=1,text='Có mưa rào nhẹ'),hours=[dict(h='%02d'%((14+i)%24),t=27-i//4,code=[80,3,61,0][i%4],p=60-i) for i in range(24)],days=[dict(code=[80,2,95,0,3,61,51][i],hi=30-i%3,lo=22+i%2,p=[70,20,80,0,10,60,40][i],d='2026-12-%02d'%(29-i if 0 else 25+i)) for i in range(7)]))
            return self.send(dict(ok=True,text='Hà Nội bây giờ trời quang, 27 độ.'))
        if p=='/api/ytcode': return self.send(dict(ok=True,code='637 686 662 222'))
        if p=='/api/ping': return self.send(dict(ok=True))
        if p=='/api/update' and a=='seen': NEWS[0]=''; return self.send(dict(ok=True))
        if p=='/api/update': return self.send(dict(ok=True,current=CUR[0],currentCode=CUR[1],status=CUR[2],working=False,percent=-1,notes='Nhắn tin giữa các loa, tiếng thiên nhiên thu thật.',newer=NEWS[0]=='moi',urls=['https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update-beta.json','https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update.json','https://github.com/phan2201/xluc-r1/releases/latest/download/update.json']))
        if p=='/api/apkupload':
            if raw[:2]!=b'PK': return self.send(dict(ok=False,error='File này không phải bản cập nhật của XLUC R1'))
            GOT.append(len(raw)); print('nhan',len(raw),flush=True); CUR[:]=['2.20',50,'đã cập nhật']; return self.send(dict(ok=True,version='2.20'))
        if p=='/api/bgmfile': return self.send(b'','audio/mpeg')
        if p=='/api/bgm':
            J=open(ROOT+'/src/vn/r1/troly/Bgm.java').read(); m=re.search('"%s", new Song\\((\\d+)'%b.get('id'),J)
            if a=='stop': return self.send(dict(ok=True,bgm=''))
            if a=='get': return self.send({'ok':True,'from':.25,'len':int(m[1])/44100})
            return self.send(dict(ok=True,bgm=b['id']))
        if p=='/api/labseen': LAB[0]=False; return self.send(dict(ok=True))
        if p=='/api/status': return self.send(dict(ok=True,mail=UNREAD[0],newVer='2.31' if NEWS[0]=='moi' else '',upd=dict(v='2.30',t='Loa nói khi làm xong việc. Tiếng thiên nhiên thu thật. Nhắn tin với người phát hành.') if NEWS[0]=='len' else None,labNew=LAB[0],sim=FT[1],locked=KEY[0]=='lock',key='off' if FT[1] or KEY[0]=='lock' else KEY[0],keyLeft=5,owner=KEY[0]=='owner',devs=6,ytInfo='Đang nối với Pixel của Lan',ip='192.168.1.3',port=8080,host='xluc-r1.local',state='sẵn sàng',volume=50,mode='xiaozhi',xzStatus='sẵn sàng',timers=T,music=False,musicUrl='',pos=0,dur=0,wakeStatus='đang chờ “loa ơi”',version='2.18',errors=2,sleep=SL,ringing=False,alarmRing=False,notes=[dict(title='Họp phụ huynh',time=540)],btRaw=True))
        if p=='/api/sleep':
            if a=='catalog': return self.send(dict(ok=True,sounds=arr('SOUNDS'),presets=arr('PRESETS')))
            if a in('start','play'): SL['mix']={x.split(':')[0]:int(x.split(':')[1]) for x in (b.get('mix') or 'rain:70,thunder:45,wind:20').split(',')}; SL['mode']=SL['mode'] or a=='start'; SL['on']=True; SL['left']=b.get('min',60)*60000
            if a=='set':
                if b['vol']>0: SL['mix'][b['id']]=b['vol']
                else: SL['mix'].pop(b['id'],None)
            if a=='timer': SL['left']=b['min']*60000
            if a in('stop','hush'): SL.update(mix={},left=0); SL['mode']=SL['mode'] and a=='hush'
            return self.send(dict(SL,ok=True))
        if p=='/api/notes':
            N[:]=[x for x in N if x['id']>0]+([dict(id=-1,sys=True,date=20261228,time=920,title='Hết bản Premium',text='Nhập key để dùng tiếp đủ tính năng. Chưa có key thì loa chuyển sang bản Free, dữ liệu vẫn còn.',color='orange',repeat='',remind=True,before=[0])] if KEY[0]=='trial' else [])
            if a=='save':
                n=b['note']; 
                if n['id']: N[:]=[x for x in N if x['id']!=n['id']]
                else: n['id']=max(x['id'] for x in N)+1
                N.append(n); return self.send(dict(ok=True,id=n['id'],message='Đã ghi'))
            if a=='delete': N[:]=[x for x in N if x['id']!=b['id']]; return self.send(dict(ok=True))
            y,m=b['y'],b['m']; f=datetime.date(y,m,1); s=f-datetime.timedelta(days=f.weekday()); d=[]
            for i in range(42):
                q=s+datetime.timedelta(days=i); k=q.year*10000+q.month*100+q.day; ld=(q-datetime.date(2026,12,9)).days%30+1
                d.append([k,ld,11,0,[x['id'] for x in N if x['date']==k or x['repeat']=='monthly' and k%100==x['date']%100]])
            return self.send(dict(ok=True,today=20261223,days=d,notes=N))
        if p=='/api/timers':
            if a=='toggle':
                for t in T:
                    if t['id']==b['id']: t['on']=b['on']
            if a=='cancel': T[:]=[t for t in T if t['id']!=b['id']]
            if a=='alarm': al=b['alarm']; print(al,flush=True); T.append(dict(al,id=al['id'] or 9,kind='alarm',at=now+3600000,left=3600000,when='sáng mai',daily=False,dur=0)); 
            return self.send(dict(ok=True,message='Đã đặt'))
        if p=='/api/sounds':
            if a=='edit':
                for x in SD:
                    if x['id']==b['id']: x.update({k:v for k,v in b.items() if k in('wake','bye','name')})
            return self.send(dict(ok=True,list=SD,wakeSound=cfg['wakeSound'],endSound=cfg['endSound']))
        if p=='/api/ledfx':
            L=open(ROOT+'/src/vn/r1/troly/LedArt.java',encoding='utf-8').read()
            def ar(n): z=L[L.index(n+' = {'):]; z=z[:z.index('};')]; return re.findall(r'"([^"]*)"',z)
            return self.send(dict(ok=True,fx=ar('EFFECTS'),pals=ar('PALETTES'),rims=ar('RIMS')))
        if p=='/api/update': return self.send(dict(ok=True,current='2.18',latest='2.19',newer=True,notes='x',status=''))
        if p=='/api/wakelearn': return self.send(dict(ok=True,samples=5,now=dict(got=2,total=5,msg='Nói “loa ơi” (3/5)',done=False)))
        if p=='/api/errors': return self.send(dict(ok=True,text='Lỗi thử',count=2))
        if p=='/api/asrtest': return self.send(dict(ok=True,working=False,step='Xong',percent=-1,error='',ready=True,ram=70,best=1.4,verdict='Dùng tạm được, phải chờ một chút.',heard='Mở nhạc trịnh',heardSec=1.9,heardLen=2.4,device='R1',rows=[dict(threads=4,beam=1,avg=1.4,load=1.1,items=[dict(said='Mở bài lạc trôi của Sơn Tùng',text='Mở bài lạc trâu của Sơn Tùng',sec=1.4,len=2.2)])]))
        if p=='/api/giong': return self.send(dict(ok=True,alive=True,ready=True,name='LAPTOP',engine='turbo',note='0.5',ms=900,voices=[dict(id='Thùy Dung',desc='Nữ · Nam · Phong cách tin tức',nu=True),dict(id='Mai Anh',desc='Nữ · Bắc · Phong cách tin tức',nu=True)]))
        if p=='/api/oaspeed': return self.send(dict(ok=True,working=False,step='Đo xong',base='https://a',rows=[dict(base='https://a',name='a',model='claude-haiku',first=900,total=1500),dict(base='https://b',name='Groq',model='x',error='lỗi 429')]))
        if p=='/api/stt': return self.send(dict(ok=True,sec=2.1,rows=[dict(svc='cf',name='Cloudflare',text='Mở bài Lạc trôi của Sơn Tùng',ms=900),dict(svc='gem',name='Gemini',text='Mở bài "Lạc Trôi" của Sơn Tùng M-TP.',ms=1400),dict(svc='groq',name='Groq',error='dịch vụ nhận dạng giọng nói hết lượt, khoảng 15 phút nữa mới có thêm',ms=5)]))
        if p=='/api/vivut': return self.send(dict(ok=True,working=False,step='Xong',percent=-1,error='',ready=True,good=True,rtf=0.55,verdict='Loa làm kịp, dùng được.',device='R1',rows=[dict(way='16',rtf=0.55,first=310,load=6.1,ram=20,items=[dict(text='a',sec=0.9,len=1.69)])]))
        if p=='/api/azure': return self.send(dict(ok=True,key=True,used=12345,free=500000,err='',region='southeastasia',ms=640))
        if p=='/api/device': return self.send(dict(ok=True,cpu=23,ramUsed=600,ramTotal=990))
        if p=='/api/log': return self.send('08:00 ok\n08:01 LỖI: thử'.encode(),'text/plain')
        if p=='/api/wifi': return self.send(dict(ok=True,info=dict(enabled=True,ssid='Nha Luc',ip='192.168.1.3',bars=3),saved=[],list=[]))
        return self.send(dict(ok=True))
http.server.ThreadingHTTPServer(('127.0.0.1',PORT),H).serve_forever()

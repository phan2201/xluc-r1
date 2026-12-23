#!/usr/bin/env python3
"""Tạo res-java/vn/r1/troly/hang.txt (hãng | loại đoán | các tiền tố MAC) từ bảng OUI công khai của IEEE có trong gói netaddr,
và broadlink.txt (mã | loại | tên) từ gói broadlink (MIT). Dùng: pip install netaddr broadlink && python3 tools/hang.py"""
import os,re,netaddr,broadlink
R=os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),'res-java/vn/r1/troly/')
t=open(os.path.join(os.path.dirname(netaddr.__file__),'eui/oui.txt'),encoding='utf8',errors='replace').read()
r=re.findall(r'^([0-9A-F]{2})-([0-9A-F]{2})-([0-9A-F]{2})\s+\(hex\)\s+(.*)$',t,re.M)
B=[('Tuya','smart',r'tuya'),('Espressif','smart',r'espressif'),('Yeelight','light',r'yeelink|yeelight'),('Xiaomi','',r'xiaomi'),('TP-Link','',r'tp-link'),('Philips Hue','light',r'signify|philips light'),
('Broadlink','smart',r'broadlink'),('Sonos','speaker',r'sonos'),('Google','smart',r'google|nest labs'),('Amazon','smart',r'amazon'),('Apple','',r'apple, inc'),('Samsung','',r'samsung electro'),('LG','',r'lg electronics|lg innotek'),('Sony','',r'sony'),
('Hikvision','camera',r'hikvision'),('Dahua','camera',r'dahua'),('Ezviz','camera',r'ezviz'),('Imou','camera',r'huacheng|imou'),('Reolink','camera',r'reolink'),('Aqara','smart',r'lumi united'),('Roborock','clean',r'roborock'),('Ecovacs','clean',r'ecovacs'),('Dreame','clean',r'dreame'),
('Midea','climate',r'midea'),('Daikin','climate',r'daikin'),('Gree','climate',r'gree electric'),('Panasonic','',r'panasonic'),('TCL','',r'\btcl\b'),('Haier','',r'haier'),('Hisense','',r'hisense'),('Skyworth','',r'skyworth'),('Roku','tv',r'\broku'),('Meross','smart',r'meross'),('SwitchBot','smart',r'woan tech'),
('IKEA','smart',r'ikea'),('Nanoleaf','light',r'nanoleaf'),('Bose','speaker',r'\bbose'),('Harman','speaker',r'harman'),('Phicomm','smart',r'phicomm'),('Beken','smart',r'beken'),('Bouffalo','smart',r'bouffalo'),('Hi-Flying','smart',r'hi-flying|high-flying'),
('Huawei','',r'huawei'),('ZTE','',r'\bzte\b'),('Viettel','',r'viettel'),('VNPT','',r'vnpt'),('Tenda','',r'tenda'),('ASUS','',r'asustek'),('OPPO','phone',r'\boppo'),('vivo','phone',r'vivo mobile'),('realme','phone',r'realme'),('Intel','pc',r'\bintel c'),('Raspberry Pi','pc',r'raspberry'),('Synology','pc',r'synology'),
('HP','',r'\bhp inc|hewlett packard$|hewlett-packard'),('Canon','printer',r'canon'),('Brother','printer',r'brother ind'),('Epson','printer',r'seiko epson')]
out=[];seen=set()
for n,k,p in B:
    l=sorted({a+b+c for a,b,c,v in r if re.search(p,v.lower())}-seen); seen|=set(l)
    if l: out.append(n+'|'+k+'|'+''.join(l))
    else: print('không có trong bảng:',n)
open(R+'hang.txt','w').write('\n'.join(out)+'\n')
s=open(broadlink.__file__).read(); s=s[s.index('SUPPORTED_TYPES'):]; o=[]
K={'sp1':'plug','sp2':'plug','sp2s':'plug','sp3':'plug','sp3s':'plug','sp4':'plug','sp4b':'plug','bg1':'plug','ehc31':'plug','mp1':'plug','mp1s':'plug','lb1':'light','lb2':'light','a1':'sensor','a2':'sensor','S1C':'sensor','s2':'sensor','s3':'sensor','hvac':'climate','hysen':'climate','dooya':'appliance','dooya2':'appliance','wser':'appliance'}
for c,b in re.findall(r'\n    (\w+): \{(.*?)\n    \}',s,re.S):
    for h,m in re.findall(r'(0x[0-9A-Fa-f]+): \("([^"]*)"',b): o.append('%X:%s:%s'%(int(h,16),K.get(c,'remote'),m))
open(R+'broadlink.txt','w').write('\n'.join(o)+'\n')
print(len(seen),'tiền tố,',os.path.getsize(R+'hang.txt'),'byte;',len(o),'mẫu Broadlink')

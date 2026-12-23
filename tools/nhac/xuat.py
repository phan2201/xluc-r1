#!/usr/bin/env python3
"""WAV đã trộn -> MP3 có lề để lặp khớp từng mẫu (xem Bgm.java), in bảng SONGS và chép vào Bgm.java.
Dùng: xuat.py <thư mục wav> <thư mục ra> <Bgm.java>"""
import glob,hashlib,os,re,subprocess,sys
import numpy as np
from scipy.io import wavfile
src,out,java=sys.argv[1:4]; os.makedirs(out,exist_ok=True)
SR,PRE,POST=44100,11025,22050
rows=[]
def one(f):
    n=os.path.basename(f)[:-4]; sr,x=wavfile.read(f); assert sr==SR and x.ndim==2 and x.dtype==np.int16,f
    y=np.concatenate([x[-PRE:],x,x[:POST]]); d=f'{out}/{n}.mp3'
    subprocess.run(['ffmpeg','-v','error','-y','-f','s16le','-ar',str(SR),'-ac','2','-i','-','-c:a','libmp3lame','-q:a','3','-map_metadata','-1','-id3v2_version','0','-write_xing','0','-fflags','+bitexact',d],input=y.tobytes(),check=True)
    return n,len(x),hashlib.sha256(open(d,'rb').read()).hexdigest(),os.path.getsize(d)
from concurrent.futures import ThreadPoolExecutor
with ThreadPoolExecutor(4) as ex: rows=sorted(ex.map(one,glob.glob(src+'/*.wav')))
t=open(java).read(); body=''.join(f'        SONGS.put("{n}", new Song({l}, "{h}"));\n' for n,l,h,_ in rows)
t=re.sub(r'(?s)(//tạo|// tạo)( bằng tools/nhac/xuat\.py\n).*?(    \}\n)',lambda m:m[1]+m[2]+body+m[3],t,1); open(java,'w').write(t)
print(len(rows),'bản,',round(sum(r[3] for r in rows)/1e6,1),'MB')

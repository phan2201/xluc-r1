// DEMO: giả lập loa để xem giao diện mà không cần loa thật
(function(){
var cfg={mode:'xiaozhi',xzOtaUrl:'https://api.tenclass.net/xiaozhi/ota/',oaUrl:'https://api.groq.com/openai/v1',oaKey:'',oaModel:'',
 claudeKey:'',claudeModel:'claude-opus-5-5',effort:'low',webSearch:'true',systemPrompt:'',sttUrl:'https://api.groq.com/openai/v1/audio/transcriptions',
 sttKey:'****a1b2',sttModel:'whisper-large-v3-turbo',ttsMode:'google',wakeMode:'false',wakeWords:'loa ơi, ơi loa',radioUrl:'',
 musicServer:'',musicPiped:'true',micSource:'1',sampleRate:'16000',vadMin:'300',wakeEngine:'vosk',wakeConf:'0.45',
 hostName:'xluc-r1',ledOn:'true',ledIdle:'504',ledListening:'501',ledThinking:'505,309,503',ledSpeaking:'204',ledMusic:'309',keepFront:'true',autoUpdate:'true',updateUrl:'',rimOn:'true',rgbMode:'rainbow',rgbColor:'255',rgbSpeed:'3',ledStatus:'true',wakeSound:'bakayaro'};
var st={ip:'192.168.1.3',port:8088,state:'sẵn sàng',volume:60,music:false,musicUrl:'',queue:0,micRate:16000,micLevel:0,wakeMode:false,mode:'xiaozhi',
 xzStatus:'chờ kích hoạt — mã 482915',xzCode:'482915',deviceId:'02:3f:a1:7c:9e:44',oaModel:'(chưa chọn)',lastQ:'',lastA:'',version:'1.9.2',musicServer:false,busy:false,wakeStatus:'tắt',led:true,front:true,host:'xluc-r1.local'};
var logs=['05:20:01  Đã nạp 13 chứng chỉ gốc bổ sung','05:20:02  Đã khởi động (xiaozhi)','05:20:02  Cổng 8080 đang bị app khác dùng, chuyển sang cổng 8088',
 '05:20:02  Trang điều khiển: http://192.168.1.3:8088','05:20:03  OTA: websocket=wss://api.tenclass.net/xiaozhi/v1/, mã kích hoạt=482915'];
function t(){return new Date().toTimeString().slice(0,8)}function L(m){logs.push(t()+'  '+m)}
var actTimer=setTimeout(function(){st.xzCode='';st.xzStatus='sẵn sàng';L('Kích hoạt thành công')},12000);
var QA=[['Hôm nay Hà Nội có mưa không?','Hôm nay Hà Nội nhiều mây, chiều tối có thể có mưa rào nhẹ, nhiệt độ khoảng 18 đến 23 độ. Bạn nhớ mang ô nhé.'],
 ['Kể một câu chuyện cười ngắn','Có anh hỏi bạn: sao cậu đi làm muộn thế? Bạn đáp: tại biển báo ghi “Trường học, đi chậm lại” mà!'],
 ['Mấy giờ rồi?','Bây giờ là '+new Date().getHours()+' giờ '+new Date().getMinutes()+' phút.']],qi=0;
function talk(q,a,cb){st.state='đang nghe';st.busy=true;setTimeout(function(){st.lastQ=q;st.lastA='';st.state='đang chờ trả lời';L('Nghe được: '+q)},1800);
 setTimeout(function(){st.lastA=a;st.state='đang nói';L('Trợ lý: '+a);cb&&cb(a)},3300);setTimeout(function(){if(st.busy){st.state='sẵn sàng';st.busy=false;L('Trợ lý nói xong')}},7500)}
function R(o,ms){return new Promise(function(res){setTimeout(function(){res({json:function(){return Promise.resolve(JSON.parse(JSON.stringify(o)))},
 text:function(){return Promise.resolve(logs.join('\n'))}})},ms||60)})}
window.fetch=function(url,opt){var p=url.replace(/^\/api\//,'').split('?')[0],b={};try{b=JSON.parse(opt&&opt.body||'{}')}catch(e){}
 switch(p){
 case 'status':st.wakeStatus=cfg.wakeMode==='true'?(cfg.wakeEngine==='vosk'?'đang chờ “'+cfg.wakeWords.split(',')[0].trim()+'”':'dùng Groq'):'tắt';st.mode=cfg.mode;st.wakeMode=cfg.wakeMode==='true';st.musicServer=!!cfg.musicServer;
   if(cfg.mode==='openai')st.oaModel=cfg.oaModel||'openai/gpt-oss-120b (tự chọn)';return R(st,30);
 case 'config':if(Object.keys(b).length){for(var k in b){if(/Key$/.test(k)&&String(b[k]).indexOf('****')===0)continue;
   cfg[k]=(/Key$/.test(k)&&b[k])?'****'+String(b[k]).slice(-4):b[k]}L('Đã lưu cài đặt')}return R(cfg);
 case 'listen':var x=QA[qi++%QA.length];talk(x[0],x[1]);return R({ok:true});
 case 'ask':return new Promise(function(res){talk(b.text,'(Demo) Câu trả lời mẫu cho: “'+b.text+'”. Trên loa thật, câu trả lời được đọc thành tiếng.',
   function(a){res({json:function(){return Promise.resolve({ok:true,answer:a})}})})});
 case 'say':if(!b.text)return R({ok:false,error:'Hãy nhập câu cần đọc'});st.state='đang nói';L('Đọc: '+b.text);setTimeout(function(){st.state='sẵn sàng'},3000);return R({ok:true});
 case 'play':if(!b.url)return R({ok:false,error:'Hãy nhập tên bài hát hoặc dán link'});
   var radio=/^radio:/i.test(b.url),title=radio?'Radio '+b.url.replace(/^radio:\s*/i,''):(/youtu|zing/.test(b.url)?'Lạc Trôi – Sơn Tùng M-TP':b.url.replace(/^./,function(c){return c.toUpperCase()}));
   st.musicUrl=title;st.music=false;st.queue=radio?0:2;setTimeout(function(){st.music=true;L('Đang phát: '+title)},800);return R({ok:true,title:title},900);
 case 'next':if(st.queue>0){st.queue--;st.musicUrl='Bài tiếp theo '+(3-st.queue)}else{st.music=false;st.musicUrl=''}return R({ok:true});
 case 'stop':st.music=false;st.musicUrl='';st.queue=0;return R({ok:true});
 case 'volume':if('percent' in b)st.volume=b.percent;return R({ok:true,volume:st.volume});
 case 'reset':return R({ok:true});
 case 'stoplisten':st.busy=false;st.state='sẵn sàng';L('Người dùng dừng phiên Xiaozhi');return R({ok:true});
 case 'button':st.busy=!st.busy;return R({ok:true});
 case 'led':L('Thử đèn: '+b.code);return R({ok:true,available:true});
 case 'models':return R({ok:true,models:['llama-3.1-8b-instant','llama-3.3-70b-versatile','openai/gpt-oss-120b','openai/gpt-oss-20b','qwen/qwen3-32b']},500);
 case 'musiccheck':return cfg.musicServer?R({ok:true,yt_dlp:'2026.12.12',ffmpeg:true,cookies:false},700):R({ok:false,error:'Chưa nhập địa chỉ máy chủ nhạc'});
 case 'mictest':return R({ok:true,rate:16000,avg:212,max:4870,vadMin:300},3000);
 case 'update':var u={ok:true,current:'1.9',currentCode:13,status:'đang dùng bản mới nhất (1.9)',working:false,percent:-1,url:'',defaultUrl:'https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update.json',newer:false};
  if(b.action==='check'){u.latest='1.9.1';u.latestCode=14;u.newer=true;u.status='có bản mới 1.9.1';u.notes='Sửa lỗi nhỏ, nhanh hơn khi tìm bài'}
  if(b.action==='method')return R({ok:true,method:'ADB qua mạng của loa'},800);
  if(b.action==='install'){u.working=true;u.status='đang tải bản 1.9.1: 35%'}
  return R(u,b.action?700:60);
 case 'wakesound':L('Phát âm báo: '+cfg.wakeSound);return R({ok:true,wakeSound:cfg.wakeSound,custom:false});
 case 'wakeupload':cfg.wakeSound='custom';L('Đã lưu âm báo tự chọn');return R({ok:true,seconds:1.4,wakeSound:'custom'},600);
 case 'log':return R({});
 }return R({ok:false,error:'demo'})};
})();

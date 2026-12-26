'use strict';
const capability=new URLSearchParams(location.hash.slice(1)).get('cap')||'';history.replaceState(null,'',location.pathname);
const $=id=>document.getElementById(id);
async function request(route,method='GET'){const r=await fetch(route,{method,headers:{Authorization:'Bearer '+capability}});if(!r.ok)throw Error(r.status===401?'请使用项目中的 Open-ControlPanel.ps1 打开控制页。':'操作未完成，请稍后重试。');return r.json();}
async function refresh(){try{const s=await request('/admin/status');$('status').textContent=(s.paired?'已配对：'+s.device:'尚未配对手机')+' · '+(s.active?'通话测试进行中，收到 '+s.received_frames+' 帧音频':'等待连接');$('lan-status').textContent=s.lan&&s.lan.enabled?'局域网已开启：'+s.lan.address+':'+s.lan.port+' · 加密连接':'局域网未开启：运行 Start-LanTest.ps1 后在手机通过 USB 保存连接。';}catch(e){$('status').textContent=e.message;}}
$('refresh').onclick=refresh;$('pair').onclick=async()=>{try{const r=await request('/admin/pair-code','POST');$('code').textContent=r.code;$('result').textContent='2 分钟内有效。';setTimeout(()=>{$('code').textContent='';},120000);}catch(e){$('result').textContent=e.message;}};
$('unpair').onclick=async()=>{if(!confirm('清除配对并结束当前测试通话？'))return;try{await request('/admin/unpair','POST');$('code').textContent='';refresh();}catch(e){$('result').textContent=e.message;}};refresh();

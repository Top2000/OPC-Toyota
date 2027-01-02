/* Local logic/integration smoke tests. Run: node test_self.js
   No car, browser or external libraries are required. DOM and adapter are mocks. */
'use strict';
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const oldSource=process.argv.find(a=>a.startsWith('--source='));
const html=fs.readFileSync(oldSource?oldSource.slice(9):require('node:path').join(__dirname,'app/src/main/assets/index.html'),'utf8');
class Element{
 constructor(){this.children=[];this.value='';this.textContent='';this.hidden=false;this.disabled=false;this.dataset={};this.style={setProperty(){}};this.classList={toggle(){}};this.width=320;this.height=320;}
 append(...nodes){this.children.push(...nodes)} replaceChildren(...nodes){this.children=nodes}
 addEventListener(){} setAttribute(){} removeAttribute(){} remove(){} click(){}
 getContext(){return new Proxy({}, {get:(t,k)=>t[k]||(()=>{}),set:(t,k,v)=>(t[k]=v,true)})}
}
const elements=new Map(),commands=[];
const get=id=>{if(!elements.has(id))elements.set(id,new Element());return elements.get(id)};
get('baud').value='38400';
const nativeMode=process.argv.includes('--classic')?'classic':process.argv.includes('--ble')?'ble':null;
get('btMode').value=nativeMode||'classic';
for(const [id,n] of [['bleService','1'],['bleWrite','2'],['bleNotify','3']])get(id).value='6e40000'+n+'-b5a3-f393-e0a9-e50e24dcca9e';
let openedId=null,openedMode=null,failNext=false,openedProfiles=[],approveClear=true,clearCount=0,reconnectCount=0;const benchmark=process.argv.includes('--benchmark'),missingRpm=process.argv.includes('--missing-rpm');const fallback=process.argv.includes('--fallback'),noOil=process.argv.includes('--no-oil');
const responses={'03':'43 01 01 33','07':'47 00','0A':'4A 01 01 33',ATZ:'ELM327 v2.2',ATE0:'OK',ATL0:'OK',ATS1:'OK',ATH0:'OK',ATSP0:'OK','0100':'SEARCHING...\r41 00 18 3A 80 01','0120':'41 20 00 02 20 01','0140':'41 40 40 00 00 14',ATDP:'AUTO, ISO 15765-4 (CAN 11/500)','010D':'41 0D 48','010C':'41 0C 1A F8','0105':'41 05 80','015C':'41 5C 82','0142':'41 42 37 78','012F':'41 2F A1','010B':'41 0B 70','0133':'41 33 64','010F':'41 0F 40','0104':'41 04 64','0111':'41 11 35','015E':'41 5E 00 5E'};
Object.assign(responses,{'015B':'41 5B 99','0110':'41 10 01 2C','0146':'41 46 3A','011F':'41 1F 00 64','0106':'41 06 82','0107':'41 07 7D'});
if(noOil){delete responses['015C'];delete responses['015B']}
if(benchmark){const allowed=new Set(['010D','010C','0105','0133','010F','0104','0111','0110','015B','0106','0107']);for(const key of Object.keys(responses))if(/^01[0-9A-F]{2}$/.test(key)&&!allowed.has(key))delete responses[key]}
for(const base of [0,32,64]){
 let bits=0;for(let i=1;i<=32;i++)if(responses['01'+(base+i).toString(16).toUpperCase().padStart(2,'0')]||(i===32&&base<64))bits=(bits|(1<<(32-i)))>>>0;
 const hx=bits.toString(16).toUpperCase().padStart(8,'0').match(/../g).join(' ');
 responses['01'+base.toString(16).toUpperCase().padStart(2,'0')]='41 '+base.toString(16).toUpperCase().padStart(2,'0')+' '+hx
}
function responseFor(cmd){
 if(missingRpm&&cmd==='010C'&&responses[cmd]!=='41 0C 00 00')return '41 0C 00 00\r41 0C 1A F8';
 if(responses[cmd])return responses[cmd];
 if(/^01[0-9A-F]{4}$/.test(cmd)){
  if(fallback)return 'NO DATA';
  const a=responses['01'+cmd.slice(2,4)],b=responses['01'+cmd.slice(4)];
  return a?.startsWith('41 ')&&b?.startsWith('41 ')?a+' '+b.slice(3):'NO DATA';
 }
 return 'NO DATA'
}
const serial={
 addEventListener(){},
 async requestPort(){let c,open=false;return{
 async open(){open=true;this.readable=new ReadableStream({start(controller){c=controller}});this.writable=new WritableStream({write(bytes){const cmd=new TextDecoder().decode(bytes).trim();commands.push(cmd);const r=responseFor(cmd);if(open){c.enqueue(new TextEncoder().encode(r.slice(0,4)));c.enqueue(new TextEncoder().encode(r.slice(4)+'\r>'))}}})},
 async close(){open=false}
 }}
};
const mockBridge={
 connect(id,mode,service,write,notify){openedId=id;openedMode=mode;openedProfiles.push([service,write,notify]);setTimeout(()=>{if(openedId===id){if(failNext){failNext=false;context.window.nativeEvent(id,'error','cancelled')}else context.window.nativeEvent(id,'ready','')}},5)},
 reconnect(id,mode,service,write,notify){reconnectCount++;this.connect(id,mode,service,write,notify)},
 send(id,cmd){assert.equal(id,openedId);commands.push(cmd);const r=responseFor(cmd);setTimeout(()=>{if(openedId===id){context.window.nativeEvent(id,'data',r.slice(0,4));context.window.nativeEvent(id,'data',r.slice(4)+'\r>')}},benchmark?90:5)},
 confirmClear(id){assert.equal(id,openedId);setTimeout(()=>context.window.nativeEvent(id,approveClear?'clear-approved':'clear-denied',''),5)},
 clearDtc(id){assert.equal(id,openedId);clearCount++;commands.push('04');responses['03']='43 00';setTimeout(()=>{if(openedId===id)context.window.nativeEvent(id,'data','44\r>')},5)},
 close(id){if(openedId===id)openedId=null}
};
const context=vm.createContext({console,document:{getElementById:get,querySelectorAll:()=>[],createElement:()=>new Element(),body:new Element()},window:{scrollTo(){},addEventListener(){},...(nativeMode?{NativeBridge:mockBridge}:{})},navigator:nativeMode?{}:{serial},localStorage:{getItem(){return null},setItem(){}},setTimeout,clearTimeout,setInterval:()=>0,performance,TextEncoder,TextDecoder,Blob,ReadableStream,WritableStream,URL,crypto,confirm:()=>true});
const run=code=>vm.runInContext(code,context);
for(const [_,script] of html.matchAll(/<script>([\s\S]*?)<\/script>/g))run(script);
const until=async(fn,ms=8000)=>{const max=Date.now()+ms;while(!fn()){if(Date.now()>max)throw Error('timeout test');await new Promise(r=>setTimeout(r,20))}};

(async()=>{
 if(benchmark){
  assert.ok(nativeMode,'benchmark must use mocked Bluetooth');
  await run('connect()');assert.equal(run('connected'),true);
  run("project.liveDashboard.keys=['speed','rpm','coolant','hybrid'];renderPids()");
  const start=commands.length,baseline=run('sampleCount'),begin=performance.now();
  run('startReading()');await new Promise(r=>setTimeout(r,8000));run('stopReading()');await until(()=>!run('polling'));
  const ms=performance.now()-begin,cmds=commands.slice(start),count=run('sampleCount')-baseline;
  const by={};for(const cmd of cmds){if(/^01[0-9A-F]{2,4}$/.test(cmd))for(const id of cmd.slice(2).match(/../g))by[id]=(by[id]||0)+1}
  await run('disconnect()');console.log(JSON.stringify({version:oldSource?'1.0':'1.1',durationMs:Math.round(ms),mockReplyMs:90,queries:cmds.length,samples:count,speedQueries:by['0D']||0,rpmQueries:by['0C']||0,backgroundQueries:Object.entries(by).filter(([id])=>!['0D','0C','05','5B'].includes(id)).reduce((a,[,n])=>a+n,0)}));return
 }
 assert.equal(run("project.vehicle.engineCode"),'2ZR-FXE');
 assert.equal(run("project.vehicle.year"),2024);
 assert.equal(run("KEYS.length"),19);
 assert.equal(run("decodeMode01('41 5B 99','hybrid')"),60);
 assert.equal(run("decodeMode01('41 5C 82','oil')"),90);
 assert.equal(run("decodeMode01('41 10 01 2C','maf')"),3);
 assert.equal(run("decodeMode01('41 06 82','stft')"),1.5625);
 assert.equal(run("decodeMode01('NO DATA','oil')"),null);
 assert.equal(run("decodeGroup('41 0D 48 0C 1A F8',['speed','rpm']).rpm"),1726);
 assert.equal(run("deriveMetrics({rate:5,speed:100}).consumption"),5);
 assert.equal(run("deriveMetrics({rate:5,speed:0}).consumption"),null);
 assert.throws(()=>run("cleanProject({format:'opel-ipc-editor-project',version:3})"));
 for(const cmd of ['04','2701','2E123400','ATSH7E0','221154','010D0D','010D99'])assert.throws(()=>run('validateCommand('+JSON.stringify(cmd)+')'));
 assert.equal(get('liveTileGrid').children.length,6);
 run("$('allTiles').onclick()");assert.equal(get('liveTileGrid').children.length,19);
 await run('connect()');assert.equal(run('connected'),true);
 assert.equal(run('supported.has(0x5B)'),!noOil);
 assert.equal(run('supported.has(0x5C)'),!noOil);
 assert.equal(run('project.pollScope'),'tiles');
 assert.equal(run("cleanProject(defaults()).pollScope"),'tiles');
 assert.equal(run("pollPeriod('rpm',new Set(['rpm']))"),200);
 assert.equal(run("pollPeriod('coolant',new Set(['coolant']))"),600);
 assert.equal(run("pollPeriod('rpm',new Set())"),8000);
 assert.equal(run("missDelay('rpm',new Set(['rpm']),3)"),6000);
 run('startReading()');await until(()=>run("sampleCount>=1 && (liveValues.hybrid!==undefined && liveValues.oil!==undefined) && (supported.has(0x5B)?Number.isFinite(liveValues.hybrid):true) && (supported.has(0x5C)?Number.isFinite(liveValues.oil):true)"),12000);
 assert.equal(run('groupState'),fallback?'off':'on');
 assert.equal(run('liveValues.hybrid'),noOil?null:60);
 assert.equal(run('liveValues.oil'),noOil?null:90);
 run('stopReading()');await until(()=>!run('polling'));
 // Selected tiles exclude every other PID, including after layout change.
 run("project.liveDashboard.keys=['speed','rpm'];renderPids()");
 const focusStart=commands.length;
 run('startReading()');await new Promise(r=>setTimeout(r,1100));
 assert.ok(commands.slice(focusStart).length>=3);
 assert.ok(commands.slice(focusStart).every(c=>['010D','010C','010D0C','010C0D'].includes(c)));
 if(missingRpm){assert.equal(run('connected'),true);assert.equal(run('liveValues.rpm'),null);assert.ok(run('readStats.perPid.rpm.missing')>=1)}
 run("project.liveDashboard.keys=['maf'];renderPids()");
 await until(()=>run('Number.isFinite(liveValues.maf)'),3000);
 assert.equal(run('liveValues.speed'),null);
 run("project.pollScope='all';$('pollScope').value='all'");
 await until(()=>run('Number.isFinite(liveValues.speed)'),4000);
 assert.ok(run("samples.some(s=>s.scope==='tiles'&&Object.hasOwn(s.metricAgeMs,'speed'))"));
 run("download=(data,name,type)=>{globalThis.testCSV={data,name,type}};exportCSV()");
 const csv=run('testCSV.data').trim().split(/\r?\n/);
 assert.equal(csv[0].split(';').length,40);
 assert.ok(csv[0].includes('wiek_ms: Prędkość'));
 assert.ok(csv[0].includes('zakres_odczytu'));
 assert.ok(csv.every(row=>row.split(';').length===40));
 run("project.pollScope='tiles';project.liveDashboard.keys=['speed','rpm','coolant','hybrid','oil'];");
 if(nativeMode){
  const before=openedId;context.window.nativeEvent(openedId,'error','test transport failure');
  await until(()=>reconnectCount>=1&&run('connected && running'),12000);
  assert.notEqual(openedId,before);
 }
 run('stopReading()');await until(()=>!run('polling'));
 await run('readDtc()');assert.equal(run("dtcSnapshot.groups['03'].codes[0]"),'P0133');
 if(nativeMode){
  approveClear=false;await run('clearDtc()');assert.equal(clearCount,0);
  await run('readDtc()');approveClear=true;responses['010D']='41 0D 00';responses['010C']='41 0C 00 00';
  await run('clearDtc()');assert.equal(clearCount,1);
  assert.equal(run("dtcSnapshot.groups['03'].codes.length"),0);
  assert.equal(run("dtcSnapshot.groups['0A'].codes[0]"),'P0133');
 }else assert.equal(run('canClearDtc()'),false);
 await run('disconnect()');
 assert.equal(run('connected'),false);
 console.log('PASS',nativeMode||'serial',fallback?'single fallback':'group','no oil/hybrid:',noOil,'missing RPM:',missingRpm,'requests:',commands.length);
})().catch(err=>{console.error(err);process.exit(1)});

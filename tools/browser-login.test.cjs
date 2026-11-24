const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {JSDOM} = require('jsdom');
const source = fs.readFileSync(path.join(__dirname,'../school-browser/src/main/scripts/bit-login-form.js'),'utf8');
function fixture(extra='',url='https://sso.bit.edu.cn/cas/login') {
  const dom = new JSDOM(`<form action="/cas/login"><input name="username" autocomplete="username"><input type="password" name="password">${extra}<button type="submit">登录</button></form>`,{url,runScripts:'outside-only'});
  const win=dom.window;
  win.HTMLElement.prototype.getClientRects=function(){return this.hidden || this.type==='hidden' ? [] : [{}];};
  win.HTMLElement.prototype.scrollIntoView=function(){};
  let clicks=0, events=[];
  win.document.querySelector('button').addEventListener('click', e=>{e.preventDefault();clicks++;});
  for(const input of win.document.querySelectorAll('input')) input.addEventListener('input',()=>events.push(input.name));
  return {win,run:args=>JSON.parse(win.eval(`(${source})(${JSON.stringify(args)})`)),get clicks(){return clicks;},events,close:()=>win.close()};
}
const fill={action:'fill',account:'sample-account',password:'sample-secret'};
test('uses official input events and original submit handler without returning secrets',()=>{
  const f=fixture();try {
    const result=f.run(fill);assert.deepEqual(result,{status:'submitted'});assert.equal(f.clicks,1);
    assert.equal(f.win.document.querySelector('[name=username]').value,fill.account);
    assert.equal(f.win.document.querySelector('[name=password]').value,fill.password);
    assert.deepEqual(f.events,['username','password']);
  }finally{f.close();}
});
test('visible captcha fills credentials but never submits or overwrites the code',()=>{
  const f=fixture('<input name="captcha" value="user-code">');try{
    assert.deepEqual(f.run(fill),{status:'captcha'});assert.equal(f.clicks,0);
    assert.equal(f.win.document.querySelector('[name=captcha]').value,'user-code');
  }finally{f.close();}
});
test('inspect cannot submit credentials again',()=>{
  const f=fixture();try{f.run(fill);for(let i=0;i<5;i++)assert.equal(f.run({action:'inspect'}).status,'ready');assert.equal(f.clicks,1);}finally{f.close();}
});
test('login helper never fills external origins or other official routes',()=>{
  for(const url of ['https://example.com/cas/login','https://sso.bit.edu.cn/cas/logout']){
    const f=fixture('',url);try{assert.equal(f.run(fill).status,'wrong_page');assert.equal(f.clicks,0);assert.equal(f.events.length,0);}finally{f.close();}
  }
});
test('rejects redirected form actions and ambiguous password fields before filling',()=>{
  const f=fixture();try{
    f.win.document.querySelector('form').action='https://example.com/login';
    assert.equal(f.run(fill).status,'unsupported');assert.equal(f.events.length,0);
    f.win.document.querySelector('form').action='/cas/login';
    f.win.document.querySelector('form').insertAdjacentHTML('beforeend','<input type="password">');
    assert.equal(f.run(fill).status,'unsupported');assert.equal(f.clicks,0);
  }finally{f.close();}
});
test('content bridge accepts fixed operations and returns only matching request replies',()=>{
  const script=fs.readFileSync(path.join(__dirname,'../school-browser/src/main/extension/bridge.js'),'utf8');
  const f=fixture();try{
    let receive;const sent=[];
    f.win.browser={runtime:{connectNative:name=>{assert.equal(name,'qingke_school');return {onMessage:{addListener:fn=>receive=fn},postMessage:message=>sent.push(message)};}}};
    f.win.qingke_login=f.win.eval(`(${source})`);
    f.win.eval(script);receive({id:7,op:'login',args:{action:'inspect'}});
    assert.equal(sent[0].id,7);assert.equal(JSON.parse(sent[0].result).status,'ready');
    receive({id:8,op:'unknown',args:{}});assert.equal(sent[1].result,'null');assert.equal(f.clicks,0);
  }finally{f.close();}
});

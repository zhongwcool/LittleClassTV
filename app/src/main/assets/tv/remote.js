function bootTV(options) {
  'use strict';
  const id = name => document.getElementById(name);
  const all = (query, root=document) => [...root.querySelectorAll(query)];
  const stage = id('stage');
  if (!stage || !id('next') || !id('count')) return false;
  const guideHint = stage.querySelector('#guide-hint');
  const visualDemo = stage.hasAttribute('data-visual-demo');
  const measure=()=>document.documentElement.style.setProperty('--television',innerHeight+'px');
  measure();
  window.addEventListener('resize',measure);
  const course = window.tvCourse;
  const menu = id('index');
  const storage = 'tv/v1/'+options.book;
  const make = (parent,cls,text) => {
    const el=document.createElement('div');
    el.className=cls;
    if(text)el.textContent=text;
    parent.appendChild(el);
    return el;
  };
  const layer = name => {const node=make(document.body,'');node.id='tv-'+name;return node};
  const panel=layer('panel'), line=guideHint || layer('line'), pager=layer('pager');
  let mode='teach', highlights=[], pos=0, tool=0, cols=1, action='', title='', hint='';
  let timer, readTimer, memory={}, pointed;
  function read() {
    const [page,count]=id('count').textContent.split('/').map(Number);
    return {index:page-1,count};
  }
  function save() {
    try {
      memory.lesson=course?.remember();
      memory.fields=Object.fromEntries(all('#index select').map(s=>[s.id,s.value]));
      memory.motion=document.querySelector('#transitions input:checked')?.value;
      localStorage.setItem(storage,JSON.stringify(memory));
    } catch {}
  }
  function notify(message,delay=2500) {
    window.clearTimeout(timer);
    // Reserve the lower edge for live captions and the row of clothes.
    line.classList.toggle('above', !!stage.querySelector('.ribbon,.mini-rail'));
    line.classList.toggle('compact', !!stage.querySelector('.chips,.tiles'));
    line.textContent=message;
    if(delay)timer=setTimeout(()=>line.replaceChildren(),delay);
  }
  function pageInfo() {
    if(guideHint)return; // The guides keep the page counter and key hints on screen.
    const {index,count}=read();
    clearTimeout(readTimer);
    pager.textContent=id('chapter').textContent;
    const track=document.createElement('i');
    const fill=document.createElement('span');
    fill.style.width=(index+1)/count*100+'%';
    track.append(fill);
    const b=document.createElement('b');
    b.textContent=(index+1)+' / '+count;
    pager.append(track,b);
    readTimer=setTimeout(()=>pager.replaceChildren(),2100);
  }
  const clearMark=()=>{pointed?.classList.remove('tv-point');pointed=null};
  function teach() {
    clearMark();
    mode='teach';
    if(menu?.open) menu.close();
    panel.replaceChildren();
    line.replaceChildren();
    save();
  }

  // A navigation key never presses a tile. Only OK activates it.
  const targets=()=>all('button:not([disabled])',stage).filter(node=>{
    const r=node.getBoundingClientRect(), css=getComputedStyle(node);
    return !node.closest('[hidden],[inert],[aria-hidden=true]') && r.width>1 && r.height>1 &&
        css.visibility!=='hidden' && r.bottom>0 && r.top<innerHeight;
  });
  function point(node) {
    clearMark();
    if(!node){ teach();return }
    pointed=node;
    node.classList.add('tv-point');
  }
  function interact() {
    const items=targets();
    if(!items.length)return notify(guideHint?'按 OK 或 → 继续':'本页可按 OK 重听，按 → 继续');
    mode='pick';
    pager.replaceChildren();
    point(items.find(b=>b.matches('[data-answer],[data-spot],[data-add]')) || items[0]);
    const verb=visualDemo?'确认':stage.querySelector('[data-answer]')?'答题':'点读';
    notify('方向键  选择　　OK  '+verb+'　　返回  结束互动',0);
  }
  function move(key) {
    const nodes=targets();
    if(!nodes.includes(pointed))return point(nodes[0]);
    const vertical=key==='UP'||key==='DOWN';
    const sign=key==='LEFT'||key==='UP'?-1:1;
    const axis=vertical?'y':'x',cross=vertical?'x':'y';
    const rect=node=>{
      const r=node.getBoundingClientRect();
      return {x:r.left+r.width/2,y:r.top+r.height/2,w:r.width,h:r.height};
    };
    const s=rect(pointed);
    let best=Infinity, choice;
    for(const n of nodes){
      if(n===pointed)continue;
      const t=rect(n);
      const straight=sign*(t[axis]-s[axis]), side=Math.abs(t[cross]-s[cross]);
      if(straight<1)continue;
      const score=straight+side*2.3+side*side/straight;
      if(score<best){best=score;choice=n}
    }
    if(choice)point(choice);
    else if(!vertical && nodes.length>1) {
      // At the edge, horizontal traversal also reaches irregular or nested layouts.
      point(nodes[(nodes.indexOf(pointed)+sign+nodes.length)%nodes.length]);
    }
  }
  function selectPoint() {
    const before=read().index;
    const node=pointed;
    if(!node?.isConnected)return interact();
    const list=targets(),offset=list.indexOf(node);
    const r=node.getBoundingClientRect();
    node.dispatchEvent(new MouseEvent('click',{bubbles:true,clientX:r.left+r.width/2,clientY:r.top+r.height/2}));
    if(read().index!==before) {teach(); pageInfo()}
    else {
      const after=targets();
      point(after.includes(node)?node:after[offset] || after[0]);
      save();
    }
  }
  function draw() {
    panel.className='tv-mode-'+mode;
    panel.replaceChildren();
    const sheet=make(panel,'tv-sheet');
    if(title)make(sheet,'tv-name',title);
    const grid=make(sheet,'tv-grid');
    grid.style.gridTemplateColumns='repeat('+cols+',minmax(0,1fr))';
    highlights.forEach((item,i)=>{
      const el=make(grid,'tv-item'+(item.on?' marked':'')+(pos===i?' focused':''),item.text);
      if(item.detail) {
        const sub=document.createElement('span');
        sub.textContent=item.detail;
        el.append(sub);
      }
    });
    if(hint)make(sheet,'tv-hint',hint);
  }
  function list(kind,name,items,columns,focus=0,footer='方向键选择　　 OK 确认　　 返回上一级') {
    line.replaceChildren();pager.replaceChildren();
    mode=kind; title=name; highlights=items; cols=columns;
    pos=Math.min(Math.max(0,focus),items.length-1);
    hint=footer;
    draw();
  }
  const fire=target=>{teach();id(target)?.click()};
  const host=cmd=>{teach();action=cmd};
  function tools(focus=0) {
    if(menu?.open)menu.close();
    course?.stop();
    const items=[
      {text:'课程目录',run:directory},
      ...(id('skip') && !id('skip').hidden?[{text:'跳过本环节',run:()=>fire('skip')}]:[]),
      ...(!guideHint && !visualDemo?[{text:'授课设置',run:preferences}]:[]),
      {text:'从头开始',run:()=>{ teach(); course?.seek(0);pageInfo() }},
      ...(options.prev?[{text:'上一课',run:()=>host('prev')}]:[]),
      ...(options.next?[{text:'下一课',run:()=>host('next')}]:[]),
      {text:'返回选课',run:()=>host('leave')}
    ];
    list('tools','',items,items.length,focus,'');
  }
  const openMenu=()=>{ if(!menu.open)id('menu').click() };
  function directory() {
    openMenu();
    const entries=all('#chapters button:not([disabled])');
    if(!entries.length){tools();return}
    const items=entries.map((node,i)=>({
      text:node.querySelector('strong')?.textContent || node.textContent.replace(/^\d+\s*/, ''),
      detail:node.querySelector('small')?.textContent || ('第 '+(i+1)+' 环节'),
      on:node.hasAttribute('aria-current')&&node.getAttribute('aria-current')!=='false',
      run:()=>{ node.click();teach();setTimeout(pageInfo,80) }
    }));
    list('directory','课程目录',items,3,items.findIndex(it=>it.on));
  }
  const setOption=(select,value)=>{
    select.value=value;
    select.dispatchEvent(new Event('change',{bubbles:true}));
  };
  function preferences(focus=0) {
    openMenu();
    const choices=[];
    const voices=all('.bar-voices button[data-role]:not([disabled])');
    const selected=b=>b.getAttribute('aria-pressed')==='true';
    if(voices.length)choices.push({
      text:'发音角色',detail:voices.find(selected)?.textContent,
      run:()=>list('voice','发音角色',voices.map((b,i)=>({
        text:b.textContent,detail:b.dataset.slot.startsWith('male')?'男声':'女声',
        on:selected(b),run:()=>{b.click();preferences(0)}
      })),2,voices.findIndex(selected))
    });
    const slider=document.querySelector('#volume-panel input');
    if(slider) choices.push({text:'课件音量',detail:Number(slider.value)+'%',run:volume});
    const anim=all('#transitions input');
    if(anim.length)choices.push({
      text:'转场动画',detail:anim.find(el=>el.checked)?.nextElementSibling?.textContent,
      run:()=>list('option','转场动画',anim.map(el=>({
        text:el.nextElementSibling.textContent,on:el.checked,run:()=>{el.click();save();preferences(pref)}
      })),3,anim.findIndex(el=>el.checked))
    });
    for(const select of all('#index select')) {
      const name=select.getAttribute('aria-label') || select.parentElement.firstChild.textContent.trim();
      choices.push({text:name,detail:select.selectedOptions[0]?.textContent,run:()=>{
        list('option',name,[...select.options].map(o=>({
          text:o.textContent,on:o.selected,run:()=>{setOption(select,o.value);save();preferences(pref)}
        })),3,select.selectedIndex);
      }});
    }
    list('preferences','授课设置',choices,3,focus);
  }
  let pref=0;
  function volume(delta=0) {
    const input=document.querySelector('#volume-panel input');
    if(delta) {
      const snap = delta>0 ? Math.floor : Math.ceil;
      input.value=Math.max(0,Math.min(100,snap(Number(input.value)/5)*5+delta));
      input.dispatchEvent(new Event('input',{bubbles:true}));
    }
    list('volume','课件音量',[{text:'−',run:()=>volume(-5)},
      {text:input.value+'%',run:()=>id('replay').click()},{text:'+',run:()=>volume(5)}],
      3,1,'← → 调节音量　　 OK 试听　　 返回设置');
  }
  function keypress(key) {
    if(key==='BACK') {
      if(mode==='teach')return host('leave');
      if(mode==='tools'||mode==='pick')return teach();
      if(mode==='directory'||mode==='preferences')return tools(tool);
      return preferences(pref);
    }
    if(mode==='pick'){
      if(key==='OK')selectPoint();
      else if(key==='PLAY')id('replay').click();
      else move(key);
      return;
    }
    if(mode==='teach') {
      if(key==='UP')return tools();
      if(key==='DOWN')return interact();
      notify('',0);
      if(key==='LEFT')id('prev').click();
      if(key==='RIGHT')id('next').click();
      if(key==='PLAY'||key==='OK') {
        const {index,count}=read();
        if(guideHint || (key==='OK'&&(index===0||index===count-1)))id('next').click();
        else if(id('replay').disabled)notify('当前已静音，请在授课设置中调节课件音量');
        else id('replay').click();
      }
      return;
    }
    if(key==='OK'){
      if(mode==='tools')tool=pos;
      if(mode==='preferences')pref=pos;
      highlights[pos]?.run();
    } else if(mode==='volume'){
      volume(key==='LEFT'||key==='DOWN'?-5:5);
    } else if(mode==='tools'&&key==='DOWN')teach();
    else {
      const delta=({LEFT:-1,RIGHT:1,UP:-cols,DOWN:cols})[key]||0;
      if(pos+delta>=0&&pos+delta<highlights.length)pos+=delta;
      draw();
    }
  }
  window.tvKey=key=>{
    action='';
    if(key!=='STATE')keypress(key);
    return {...read(),action,mode};
  };
  function start() {
    try {memory=JSON.parse(localStorage.getItem(storage))||{}}catch{}
    if(memory.fields && menu){
      openMenu();
      for(const select of all('#index select')) {
        const v=memory.fields[select.id];
        if(v!==select.value && all('option',select).some(o=>o.value===v))setOption(select,v);
      }
      all('#transitions input').find(el=>el.value===memory.motion)?.click();
      menu.close();
    }
    setTimeout(()=>{
      if(options.resume>0 && options.resume<read().count) {
        course?.restore(memory.lesson||{});
        course?.seek(options.resume);
      }
      new MutationObserver(()=>{
        if(mode==='pick'&&!pointed?.isConnected)teach();
        save();
        if(mode==='teach')pageInfo();
      }).observe(id('count'),{childList:true,characterData:true,subtree:true});
      pageInfo();
      if(visualDemo)notify('← →  切换镜头　　 ↓  调整特效　　 ↑  授课工具',4000);
      else if(!guideHint)notify('← →  翻页　　 OK  '+(read().index?'重听':'开始')+'　　 ↑  授课工具　　 ↓  互动',4000);
    },50);
  }
  start();
  return true;
}

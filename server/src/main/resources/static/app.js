'use strict';
const root = document.getElementById('app');
let session = null, controller = new AbortController(), epoch = 0, refreshPromise = null;
let subjects = [], groups = [], currentRoute = 'home', currentData;
const urls = new Set();
try { session = JSON.parse(sessionStorage.getItem('unistudy.session')); } catch (_) { /* Private browsing may disable storage. */ }
const kinds = {lecture:'Дәріс',lab:'Зертханалық',sro:'СӨЖ',note:'Конспект',guide:'Нұсқаулық',exam:'Емтихан'};
const roles = {student:'Студент',teacher:'Оқытушы',admin:'Әкімші'};
const kazakhMonths=['қаңтар','ақпан','наурыз','сәуір','мамыр','маусым','шілде','тамыз','қыркүйек','қазан','қараша','желтоқсан'];
const kazakhWeekdays=['Жексенбі','Дүйсенбі','Сейсенбі','Сәрсенбі','Бейсенбі','Жұма','Сенбі'];
const staff = () => session && session.user.role !== 'student';
function el(tag, cls, text) { const e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }
function add(parent, ...children) { children.filter(Boolean).forEach(c => parent.append(c)); return parent; }
function button(text, fn, cls = '') { const b = el('button', cls, text); b.type = 'button'; b.addEventListener('click', fn); return b; }
function note(parent) { const n = el('div','notice'); n.setAttribute('role','status'); n.setAttribute('aria-live','polite'); parent.append(n); return n; }
function message(n, text, error = false) { n.className = 'notice' + (error ? ' error' : ''); n.textContent = text; }
function field(parent, text, name, type = 'text', value = '', required = true) { const l=el('label','',text), i=el(type==='textarea'?'textarea':'input'); i.name=name; if(type!=='textarea') i.type=type; i.value=value; i.required=required; if(type==='password') {i.maxLength=256;i.autocomplete=name==='current_password'?'current-password':'new-password';} add(parent,add(l,i)); return i; }
function select(parent, label, options, value='') { const l=el('label','',label), s=el('select'); options.forEach(([v,t])=>{ const o=el('option','',t);o.value=v;s.append(o); });s.value=value;add(parent,add(l,s));return s; }
function submit(form, label, action) { const status=note(form), b=el('button','',label);b.type='submit';form.append(b);form.addEventListener('submit',async e=>{e.preventDefault();if(b.disabled)return;b.disabled=true;message(status,'');try{await action(status);}catch(err){if(err.name!=='AbortError')message(status,err.message,true);}finally{b.disabled=false;}});return status; }
function saveSession(s) {session=s;try{s?sessionStorage.setItem('unistudy.session',JSON.stringify(s)):sessionStorage.removeItem('unistudy.session');}catch(_){} }
function cancelView() {controller.abort();controller=new AbortController();epoch++;urls.forEach(URL.revokeObjectURL);urls.clear();}
async function api(path, options={}) {
  const signal=options.signal || controller.signal, generation=epoch;
  const headers = new Headers(options.headers || {});
  if(session && !options.public)headers.set('Authorization','Bearer '+session.access_token);
  if(options.body && !(options.body instanceof FormData)){headers.set('Content-Type','application/json');options={...options,body:JSON.stringify(options.body)};}
  let response;
  try{response=await fetch('/api'+path,{...options,headers,signal,cache:'no-store'});}catch(e){if(e.name==='AbortError')throw e;throw new Error('Серверге қосылу мүмкін болмады. Интернетті тексеріп, қайта көріңіз.');}
  if(response.status===401 && session && !options.public && !options.retried){
    if(!refreshPromise){const previous=session;refreshPromise=(async()=>{const r=await fetch('/api/auth/refresh',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({refresh_token:previous.refresh_token}),cache:'no-store'});if(!r.ok)throw new Error('Сессия аяқталды. Қайта кіріңіз.');const s=await r.json();if(session===previous){saveSession(s);return s;}await fetch('/api/auth/logout',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({refresh_token:s.refresh_token}),cache:'no-store'});throw new DOMException('Aborted','AbortError');})().finally(()=>{refreshPromise=null;});}
    try{await refreshPromise;}catch(e){if(generation===epoch){saveSession(null);auth(false,e.message);}throw e;}
    if(signal.aborted || generation!==epoch)throw new DOMException('Aborted','AbortError');
    // The body is already serialized by the first attempt.
    const retry={...options,retried:true,signal}; if(typeof retry.body==='string')retry.body=JSON.parse(retry.body);
    return api(path,retry);
  }
  if(response.status===401 && session && options.retried){saveSession(null);auth(false,'Сессия аяқталды. Қайта кіріңіз.');throw new DOMException('Aborted','AbortError');}
  if(!response.ok){let data;try{data=await response.json();}catch(_){}throw new Error(data?.detail || 'Сұрау орындалмады ('+response.status+'). Қайта көріңіз.');}
  if(signal.aborted || generation!==epoch)throw new DOMException('Aborted','AbortError');
  const result=await (options.blob ? response.blob() : response.status===204 ? null : response.json());
  if(signal.aborted || generation!==epoch)throw new DOMException('Aborted','AbortError');
  return result;
}
function brand(){return add(el('div','brand'),el('span','brandmark','U'),el('span','','UniStudy'));}
function empty(parent,text){parent.append(el('div','empty',text));}
function heading(parent,title,subtitle){add(parent,add(el('header','pagehead'),el('div','eyebrow','Оқу кеңістігі'),el('h1','',title),subtitle?el('p','muted',subtitle):null));}
function dateKey(d){return d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'+String(d.getDate()).padStart(2,'0');}
function prettyDate(s){if(!s)return '';const d=new Date(s.length===10?s+'T12:00:00':s);return isNaN(d)?s:d.getDate()+' '+kazakhMonths[d.getMonth()]+' '+d.getFullYear();}
function monthTitle(d){const name=kazakhMonths[d.getMonth()];return name[0].toUpperCase()+name.slice(1)+' '+d.getFullYear();}
function todayTitle(){const d=new Date();return kazakhWeekdays[d.getDay()]+', '+d.getDate()+' '+kazakhMonths[d.getMonth()];}
async function auth(register=false, notice='') {
  cancelView();root.replaceChildren();const outer=el('div','auth'), card=el('section','card authcard');add(root,add(outer,card));
  add(card,brand(),add(el('div','authintro'),el('div','eyebrow','Білімге бір қадам жақын'),el('h1','',register?'Жаңа аккаунт':'Қош келдіңіз'),el('p','muted',register?'Тіркелу өтінімін жіберіңіз.':'Оқуыңызға қажеттінің бәрі бір жерде.')));
  add(card,add(el('div','tabs'),button('Кіру',()=>auth(false),register?'':'active'),button('Тіркелу',()=>auth(true),register?'active':'')));
  if(notice)message(note(card),notice);
  const form=el('form');card.append(form);
  const full=register?field(form,'Аты-жөні','full_name'):null;if(full)full.maxLength=200;
  const username=field(form,'Логин','username');username.autocomplete='username';username.minLength=3;username.maxLength=80;username.autocapitalize='none';username.spellcheck=false;
  const pass=field(form,'Құпиясөз','password','password');pass.autocomplete=register?'new-password':'current-password';pass.minLength=register?8:1;
  let role,group;
  if(register){role=select(form,'Рөл',[['student','Студент'],['teacher','Оқытушы']],'student');group=select(form,'Топ',[['','Топ таңдалмаған']]);role.onchange=()=>{group.parentElement.hidden=role.value!=='student';};try{const rows=await api('/groups',{public:true});rows.forEach(g=>{const o=el('option','',g.name);o.value=g.id;group.append(o);});}catch(e){if(e.name==='AbortError')return;message(note(form),e.message,true);}}
  submit(form,register?'Өтінім жіберу':'Жүйеге кіру',async status=>{
    if(register){const result=await api('/auth/register',{method:'POST',public:true,body:{username:username.value,password:pass.value,full_name:full.value,role:role.value,group_id:role.value==='student'&&group.value?Number(group.value):null}});auth(false,result.message);}
    else{const s=await api('/auth/login',{method:'POST',public:true,body:{username:username.value,password:pass.value}});saveSession(s);await route('home');}
  });
  add(card,el('p','footer',register?'Өтінімді әкімші мақұлдағаннан кейін кіре аласыз.':'Студент пен оқытушыға арналған жеке кабинет'));
}
const icons={home:'M3 10 12 3l9 7M5 9v12h5v-7h4v7h5V9',materials:'M4 4h7l2 2h7v15H4zM8 11h8M8 15h6',tasks:'M8 4H5v17h14V4h-3M9 2h6v4H9zM8 11l2 2 5-5M8 17h7',schedule:'M4 5h16v16H4zM8 2v6M16 2v6M4 10h16',profile:'M16 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0M4 21v-2a8 8 0 0 1 16 0v2'};
function icon(name){const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');svg.setAttribute('viewBox','0 0 24 24');svg.setAttribute('aria-hidden','true');const p=document.createElementNS(svg.namespaceURI,'path');p.setAttribute('d',icons[name]);svg.append(p);return svg;}
function overflowMenu(){
  const menu=el('details','overflow-menu'), toggle=el('summary','overflow-toggle');
  toggle.setAttribute('aria-label','Мәзір');toggle.title='Мәзір';toggle.append(el('span','','⋮'));
  const panel=el('div','overflow-panel');panel.setAttribute('aria-label','Қосымша навигация');
  function item(label,action,cls=''){panel.append(button(label,()=>{menu.open=false;action();},cls));}
  item('Жаңарту',()=>route(currentRoute,currentData));
  if(['materials','tasks'].includes(currentRoute))item('Іздеу және сүзгілер',()=>document.querySelector('input[name=q]')?.focus());
  if(staff())item('Материал қосу',()=>route('editor'));
  item('Менің пәндерім',()=>route('subjects'));
  item('Материалдар',()=>route('materials'));
  item('Тапсырмалар',()=>route('tasks'));
  item('Бағалар журналы',()=>route('grades'));
  item('Сабақ кестесі',()=>route('schedule'));
  if(staff())item('Топтар мен студенттер',()=>route('groups'));
  if(isAdmin())item('Басқару · аккаунттар',()=>route('admin'));
  item('Жеке кабинет',()=>route('profile'));
  item('Аккаунттан шығу',logout,'menu-signout');
  add(menu,toggle,panel);
  document.addEventListener('click',e=>{if(!menu.contains(e.target))menu.open=false;},{signal:controller.signal});
  document.addEventListener('keydown',e=>{if(e.key==='Escape'&&menu.open){menu.open=false;toggle.focus();}},{signal:controller.signal});
  return menu;
}
function shell(name){
  root.replaceChildren();const top=el('header','topbar'),avatar=button((session.user.full_name||'U').slice(0,1),()=>route('profile'),'avatar');
  avatar.setAttribute('aria-label','Жеке кабинетті ашу');
  add(top,brand(),el('span','muted topdate',todayTitle()),add(el('div','top-actions'),avatar,overflowMenu()));
  const main=el('main');main.id='content';main.tabIndex=-1;const nav=el('nav','nav');nav.setAttribute('aria-label','Негізгі навигация');
  [['home','Басты бет'],['materials','Материал'],['tasks','Тапсырма'],['schedule','Күнтізбе'],['profile','Кабинет']].forEach(([key,label])=>{const b=button('',()=>route(key),key===name?'active':'');add(b,icon(key),el('span','',label));if(key===name)b.setAttribute('aria-current','page');nav.append(b);});
  add(root,top,main,nav);return main;
}
async function subjectsPage(main){
  heading(main,'Менің пәндерім','Пән материалдары, тапсырмалар және оқытушылар.');
  if(isAdmin())main.append(button('+ Пән қосу',()=>route('subjectEditor'),'create-material'));
  const grid=el('div','grid');
  subjects.forEach(s=>{const card=add(el('article','card stack'),el('span','pill',s.code||'Пән'),el('h2','',s.name),el('p','muted',s.teacher_name),add(el('div','row'),button('Материалдар',()=>route('materials',s.id),'secondary'),button('Тапсырмалар',()=>route('tasks',s.id),'ghost')));externalLinks(card,s.external_links||[]);grid.append(card);});
  if(isAdmin())Array.from(grid.children).forEach((card,i)=>card.append(button('Пәнді және оқытушыларды өңдеу',()=>route('subjectEditor',subjects[i]),'ghost')));
  main.append(grid);if(!subjects.length)empty(main,'Пәндер әлі тағайындалмаған.');
}
async function route(name, data) {
  if(!session)return auth();cancelView();currentRoute=name;currentData=data;const main=shell(name);const generation=epoch;
  const loading=el('div','loading','Жүктелуде…');loading.setAttribute('role','status');main.append(loading);
  try{[subjects,groups]=await Promise.all([api('/subjects'),api('/groups')]);if(generation!==epoch)return;main.replaceChildren();await ({home,materials:()=>materials(main,false,data),tasks:()=>materials(main,true,data),subjects:subjectsPage,editor:()=>materialEditor(main,data),schedule,profile,groups:groupPage,grades:gradesPage,detail:()=>detail(main,data),admin:adminPage,userEditor:()=>userEditor(main,data),subjectEditor:()=>subjectEditor(main,data),lessonEditor:()=>lessonEditor(main,data)}[name]||home)(main);}
  catch(e){if(e.name==='AbortError')return;loading.remove();message(note(main),e.message,true);main.append(button('Қайта жүктеу',()=>route(name,data),'secondary'));}
}
async function home(main){
  if(isAdmin())main.append(adminShortcuts());
  const u=session.user;add(main,add(el('section','hero'),el('div','eyebrow',roles[u.role]+(u.group_name?' · '+u.group_name:'')),el('h1','',u.role==='teacher'?u.full_name.trim().replace(/^\S+\s+/, ''):u.full_name),el('p','','Бүгінгі сабақтарыңыз бен оқу материалдарыңызға өтіңіз.'),button('Материалдарды ашу →',()=>route('materials'))));
  const quick=el('div','grid');add(quick,add(el('section','card stack'),el('div','eyebrow','Сіздің пәндеріңіз'),el('div','metric',String(subjects.length)),el('p','muted','Қолжетімді оқу пәні')),add(el('section','card stack'),el('h2','','Бағалар журналы'),el('p','muted',staff()?'Бағалау мен студенттердің нәтижелері.':'Өз бағаларыңыз бен орташа нәтижеңіз.'),button('Журналды ашу →',()=>route('grades'),'secondary')));main.append(quick);
  if(staff())main.append(add(el('section','card row spread'),add(el('div','stack'),el('h2','','Топтар мен студенттер'),el('p','muted','Топ құру және жаңа студент тіркеу.')),button('Топтарды ашу',()=>route('groups'),'secondary')));
  add(main,el('h2','','Бүгінгі сабақтар'));const today=dateKey(new Date()), rows=await api('/schedule?from_date='+today+'&to_date='+today);lessons(main,rows);
  const box=el('section','stack');add(box,el('h2','','Менің пәндерім'));subjects.forEach(s=>box.append(add(el('article','card stack'),el('h3','',s.name),el('p','muted',s.teacher_name),button('Материалдар →',()=>route('materials',s.id),'ghost'))));if(!subjects.length)empty(box,'Пәндер әлі тағайындалмаған.');main.append(box);
}
function externalLinks(parent, list){const links=el('div','linklist');list.forEach(l=>{try{const u=new URL(l.url);if(u.protocol!=='https:')return;const a=el('a','',l.title+' ↗');a.href=u.href;a.target='_blank';a.rel='noopener noreferrer';links.append(a);}catch(_){}});if(links.childNodes.length)parent.append(links);}
async function materials(main, task, selectedSubject){
  heading(main,task?'Тапсырмалар':'Оқу кітапханасы',task?(staff()?'Студенттердің жіберген жұмыстарын қараңыз.':'Жұмысты ашып, жауап пен файлдарды жіберіңіз.'):'Барлық пән, барлық апта — бір іздеу.');
  if(staff())main.append(button(task?'+ Тапсырма қосу':'+ Материал қосу',()=>route('editor',{subject_id:selectedSubject,section:task?'assignment':'resource'}),'create-material'));
  const filters=el('form','filters');const query=field(filters,'Іздеу','q','search','',false);query.placeholder='Тақырып немесе файл атауы';const subject=select(filters,'Пән',[['','Барлық пән'],...subjects.map(s=>[s.id,s.name])]);const week=select(filters,'Апта',[['','Барлық апта'],['general','Жалпы материалдар'],...Array.from({length:15},(_,i)=>[i+1,(i+1)+'-апта'])]);const kind=select(filters,'Түрі',[['','Барлық түр'],...Object.entries(kinds)]);const go=el('button','','Іздеу');go.type='submit';filters.append(go);main.append(filters);
  if(selectedSubject)subject.value=String(selectedSubject);const status=note(main), results=el('div','grid'), drives=el('section','card stack');add(main,results,drives);let serial=0;
  async function search(){const ticket=++serial;go.disabled=true;message(status,'Жүктелуде…');try{const p=new URLSearchParams();if(query.value.trim())p.set('q',query.value.trim());if(subject.value)p.set('subject_id',subject.value);if(week.value)p.set('week',week.value);if(kind.value)p.set('kind',kind.value);if(task)p.set('section','assignment');const rows=await api('/materials?'+p);if(ticket!==serial)return;results.replaceChildren();message(status,rows.length+' материал табылды');rows.forEach(m=>{const card=el('article','card material');add(card,add(el('div','row'),el('span','pill',kinds[m.kind]||m.kind),el('span','meta',m.week?m.week+'-апта':'Жалпы'),!m.published?el('span','pill draft','Жоба'):null),el('h3','',m.title),el('p','muted',m.subject_name),m.description?el('p','pre',m.description.slice(0,200)+(m.description.length>200?'…':'')):null,el('p','meta',m.files.length+' файл'+(m.deadline?' · Мерзімі: '+prettyDate(m.deadline):'')),button(m.section==='assignment'?(staff()?'Жұмыстарды көру →':'Тапсырманы ашу →'):'Материалды ашу →',()=>route('detail',m),'secondary'));results.append(card);});if(!rows.length)empty(results,'Осы сүзгімен материал табылмады. Басқа пәнді немесе аптаны таңдаңыз.');drives.replaceChildren();if(!task){add(drives,el('h2','','Пән сілтемелері · Drive'));subjects.filter(s=>!subject.value||String(s.id)===subject.value).forEach(s=>{if(s.external_links?.length){drives.append(el('h3','',s.name));externalLinks(drives,s.external_links);}});}drives.hidden=task||drives.childNodes.length<2;}catch(e){if(e.name!=='AbortError')message(status,e.message,true);}finally{if(ticket===serial)go.disabled=false;}}
  filters.addEventListener('submit',e=>{e.preventDefault();search();});subject.onchange=search;week.onchange=search;kind.onchange=search;await search();
}
function fileButtons(parent, files, submission=false, onDelete=null){files.forEach(f=>{const b=button('',async()=>{const status=note(parent);b.disabled=true;let tab;try{tab=window.open('about:blank','_blank');if(tab)tab.opener=null;const blob=await api('/'+(submission?'submission-files':'files')+'/'+f.id+'/download',{blob:true});const url=URL.createObjectURL(blob);urls.add(url);if(tab){tab.location.href=url;}const a=el('a','',f.name+' — ашу / сақтау');a.href=url;a.download=f.name;a.target='_blank';a.rel='noopener';status.append(a);setTimeout(()=>{URL.revokeObjectURL(url);urls.delete(url);},120000);}catch(e){if(tab)tab.close();if(e.name!=='AbortError')message(status,e.message,true);}finally{b.disabled=false;}},'file');add(b,el('span','',f.name),el('small','',Math.max(1,Math.round(f.size/1024))+' КБ ↗'));parent.append(b);if(onDelete)parent.append(deletePanel('Файлды жою',f.name+' файлы жойылады.',()=>onDelete(f)));});}
async function detail(main,m){
  main.append(button('← '+(m.section==='assignment'?'Тапсырмалар':'Материалдар'),()=>route(m.section==='assignment'?'tasks':'materials'),'ghost back'));heading(main,m.title,m.subject_name);const card=el('section','card stack');add(card,add(el('div','row'),el('span','pill',kinds[m.kind]||m.kind),el('span','meta',m.week?m.week+'-апта':'Жалпы')),m.deadline?el('p','meta','Тапсыру мерзімі: '+prettyDate(m.deadline)):null,el('p','pre',m.description||'Сипаттама қосылмаған.'));fileButtons(card,m.files);main.append(card);if(staff())main.append(button('Материалды өңдеу / файл қосу',()=>route('editor',m),'secondary'));if(staff())main.append(deletePanel('Материалды жою','«'+m.title+'» материалы, оған тіркелген файлдар және осы тапсырмаға жіберілген студент жұмыстары жойылады.',async()=>{await api('/materials/'+m.id,{method:'DELETE'});await route(m.section==='assignment'?'tasks':'materials',m.subject_id);}));if(m.section!=='assignment')return;
  const rows=await api('/materials/'+m.id+'/submissions');
  if(staff()){add(main,el('h2','','Жіберілген жұмыстар · '+rows.length));if(!rows.length)empty(main,'Бұл тапсырмаға жұмыс әлі жіберілмеген.');rows.forEach(s=>{const box=add(el('article','card stack'),el('h3','',s.student_name),el('p','meta','Жаңартылған: '+prettyDate(s.updated_at)),el('p','pre',s.text||'Мәтінсіз жұмыс'));fileButtons(box,s.files,true);main.append(box);});return;}
  let own=rows[0];async function removeOwnFile(file){await api('/submission-files/'+file.id,{method:'DELETE'});own.files=own.files.filter(f=>f.id!==file.id);existing.replaceChildren();fileButtons(existing,own.files,true,removeOwnFile);}const form=el('form','card');add(form,el('h2','','Менің жауабым'),el('p','muted','Мәтінді сақтап, бірнеше файл қосуға болады. Бұрынғы файлдар сақталады.'));const text=field(form,'Жауап мәтіні','text','textarea',own?.text||'',false);text.maxLength=20000;const files=field(form,'Файлдар қосу','files','file','',false);files.multiple=true;add(form,el('p','muted','Әр файл: 200 МБ дейін.'));const existing=el('div','stack');fileButtons(existing,own?.files||[],true,removeOwnFile);form.append(existing);submit(form,own?'Жауапты жаңарту':'Жұмысты жіберу',async status=>{if(!text.value.trim()&&!files.files.length&&!own?.files.length)throw new Error('Жауап мәтінін немесе файлды қосыңыз.');const selected=[...files.files];if(selected.some(f=>f.size>200*1024*1024))throw new Error('Әр файл көлемі 200 МБ-тан аспауы керек.');const saved=await api('/materials/'+m.id+'/submission',{method:'PUT',body:{text:text.value}});let completed=0;try{for(const f of selected){message(status,'Мәтін сақталды. Файл жүктелуде: '+f.name);const data=new FormData();data.append('file',f);await api('/submissions/'+saved.id+'/files',{method:'POST',body:data});completed++;}}catch(e){files.value='';const fresh=await api('/materials/'+m.id+'/submissions');own=fresh[0];existing.replaceChildren();fileButtons(existing,fresh[0]?.files||[],true,removeOwnFile);throw new Error('Мәтін және '+completed+' файл сақталды. Қалған файлдарды қайта таңдаңыз. '+e.message);}files.value='';const fresh=await api('/materials/'+m.id+'/submissions');own=fresh[0];existing.replaceChildren();fileButtons(existing,fresh[0]?.files||[],true,removeOwnFile);message(status,'Жұмысыңыз сақталды. Оқытушы оны көре алады.');});main.append(form);
}
function lessons(parent,rows){if(!rows.length){empty(parent,'Бұл күнге сабақ жоспарланбаған.');return;}const box=el('section','card stack');rows.forEach(r=>{const content=add(el('div','stack'),el('h3','',r.subject_name),el('p','muted',(kinds[r.kind]||r.kind)+' · '+r.room+' · '+r.group_name),el('p','meta',r.teacher_name));if(isAdmin())content.append(button('Сабақты өңдеу',()=>route('lessonEditor',r),'ghost'));box.append(add(el('article','lesson'),add(el('div','stack'),el('time','',r.start_time),el('span','meta',r.end_time)),content));});parent.append(box);}
async function schedule(main){
  if(isAdmin())main.append(button('+ Сабақ жоспарлау',()=>route('lessonEditor'),'create-material'));
  heading(main,'Сабақ кестесі','Күнді таңдап, сабақтарды қараңыз.');let chosen=typeof currentData==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(currentData)?currentData:dateKey(new Date());let month=new Date(chosen+'T12:00:00');month.setDate(1);const card=el('section','card stack'),title=el('h2'),grid=el('div','calendar'),list=el('section','stack'),status=note(main);const prev=button('←',()=>change(-1),'ghost'),next=button('→',()=>change(1),'ghost');prev.setAttribute('aria-label','Алдыңғы ай');next.setAttribute('aria-label','Келесі ай');add(card,add(el('div','row spread'),prev,title,next),grid);add(main,card,list);let serial=0;
  async function change(delta=0){month.setMonth(month.getMonth()+delta);if(delta)chosen=dateKey(month);currentData=chosen;const ticket=++serial;message(status,'Жүктелуде…');try{const end=new Date(month.getFullYear(),month.getMonth()+1,0);const rows=await api('/schedule?from_date='+dateKey(month)+'&to_date='+dateKey(end));if(ticket!==serial)return;title.textContent=monthTitle(month);function draw(){grid.replaceChildren();['Дс','Сс','Ср','Бс','Жм','Сб','Жс'].forEach(d=>grid.append(el('span','weekday',d)));for(let i=0;i<(month.getDay()+6)%7;i++)grid.append(el('span'));for(let n=1;n<=end.getDate();n++){const key=dateKey(new Date(month.getFullYear(),month.getMonth(),n));const b=button(String(n),()=>{chosen=key;currentData=key;draw();},[chosen===key?'active':'',key===dateKey(new Date())?'today':'',rows.some(r=>r.date===key)?'haslesson':''].join(' '));b.setAttribute('aria-label',prettyDate(key));b.setAttribute('aria-pressed',String(chosen===key));grid.append(b);}list.replaceChildren(el('h2','',prettyDate(chosen)));lessons(list,rows.filter(r=>r.date===chosen));}draw();message(status,'');}catch(e){if(e.name!=='AbortError')message(status,e.message,true);}}
  await change();
}
async function logout(){const old=session;cancelView();saveSession(null);auth(false);if(old)try{await fetch('/api/auth/logout',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({refresh_token:old.refresh_token}),cache:'no-store'});}catch(_){} }
async function profile(main){const u=session.user;heading(main,'Жеке кабинет');add(main,add(el('section','hero'),el('div','eyebrow',roles[u.role]),el('h2','',u.full_name),el('p','',u.username+(u.group_name?' · '+u.group_name:''))));
  if(isAdmin())main.append(adminShortcuts());
  main.append(button('Менің пәндерім →',()=>route('subjects'),'secondary'));main.append(button('Сабақ кестесі →',()=>route('schedule'),'secondary'));if(staff())main.append(button('Топтар мен студенттер →',()=>route('groups'),'secondary'));main.append(button('Бағалар журналы →',()=>route('grades'),'secondary'));
  const form=el('form','card');add(form,el('h2','','Профильді өңдеу'));const full=field(form,'Аты-жөні','full_name','text',u.full_name),username=field(form,'Логин','username','text',u.username),pw=field(form,'Ағымдағы құпиясөз','current_password','password');full.maxLength=200;username.minLength=3;username.maxLength=80;username.autocapitalize='none';submit(form,'Өзгерістерді сақтау',async n=>{const user=await api('/auth/profile',{method:'PATCH',body:{full_name:full.value,username:username.value,current_password:pw.value}});saveSession({...session,user});pw.value='';message(n,'Профиль сақталды.');});main.append(form);
  const change=el('details','card');change.append(el('summary','','Құпиясөзді өзгерту'));const pf=el('form');const current=field(pf,'Ағымдағы құпиясөз','current_password','password'),fresh=field(pf,'Жаңа құпиясөз (кемінде 8 таңба)','new_password','password');fresh.minLength=8;submit(pf,'Құпиясөзді жаңарту',async()=>{await api('/auth/password',{method:'POST',body:{current_password:current.value,new_password:fresh.value}});saveSession(null);auth(false,'Құпиясөз өзгерді. Жаңа құпиясөзбен қайта кіріңіз.');});change.append(pf);main.append(change);main.append(button('Аккаунттан шығу',logout,'danger'));
}
async function groupPage(main){heading(main,'Топтар мен студенттер','Жаңа студент дайын аккаунтпен жүйеге кіре алады.');if(!staff())return;const create=el('form','card');add(create,el('h2','','Жаңа топ'));const name=field(create,'Топ атауы','name');name.maxLength=120;submit(create,'Топ құру',async n=>{await api('/groups',{method:'POST',body:{name:name.value}});await route('groups');});main.append(create);if(!groups.length)empty(main,'Әзірге топ жоқ. Алғашқы топты құрыңыз.');
  main.append(subjectGroupForm());for(const g of groups){const box=el('details','card');box.append(el('summary','',g.name+' · '+g.student_count+' студент'));const content=el('div','stack');box.append(content);let loaded=false;box.addEventListener('toggle',async()=>{if(!box.open||loaded)return;loaded=true;const status=note(content);try{const roster=await api('/groups/'+g.id+'/students');const list=el('div','stack');function student(s){list.append(add(el('div','divider'),el('h3','',s.full_name),el('p','muted',s.username)));}roster.forEach(student);if(!roster.length)empty(list,'Бұл топта студент жоқ.');content.append(list);const form=el('form','divider');add(form,el('h3','','Студентке аккаунт ашу'));const full=field(form,'Аты-жөні','full_name'),username=field(form,'Логин','username'),pw=field(form,'Құпиясөз (кемінде 8 таңба)','password','password');full.maxLength=200;username.minLength=3;username.maxLength=80;username.autocapitalize='none';pw.minLength=8;submit(form,'Студентті тіркеу',async n=>{const s=await api('/groups/'+g.id+'/new-student',{method:'POST',body:{full_name:full.value,username:username.value,password:pw.value}});list.querySelector('.empty')?.remove();student(s);form.reset();g.student_count++;box.firstChild.textContent=g.name+' · '+g.student_count+' студент';message(n,'Студент тіркелді. Логин: '+s.username+'. Өзіңіз енгізген құпиясөзді студентке беріңіз.');});content.append(form);}catch(e){loaded=false;if(e.name!=='AbortError')message(status,e.message,true);}});main.append(box);}
}
function subjectGroupForm(){
  const box=el('details','card');box.append(el('summary','','Топты пәнге байланыстыру'));
  const form=el('form'),subject=select(form,'Пән',subjects.map(s=>[s.id,s.name]),subjects[0]?.id),choices=el('div','stack');
  add(form,el('p','muted','Белгіленген топтар осы пәннің жарияланған материалдарын көреді. Бұрынғы байланыстар сақталады.'),choices);let inputs=[];
  function draw(){choices.replaceChildren();inputs=[];const s=subjects.find(s=>String(s.id)===subject.value);groups.forEach(g=>{const l=el('label','checkrow'),i=el('input');i.type='checkbox';i.checked=!!s?.group_ids.includes(g.id);add(l,i,el('span','',g.name));choices.append(l);inputs.push([g.id,i]);});}
  subject.onchange=draw;draw();
  submit(form,'Байланысты сақтау',async status=>{const s=subjects.find(s=>String(s.id)===subject.value);if(!s)throw new Error('Алдымен пән таңдалуы керек.');const visible=new Set(groups.map(g=>g.id));const ids=[...s.group_ids.filter(id=>!visible.has(id)),...inputs.filter(([,i])=>i.checked).map(([id])=>id)];const updated=await api('/subjects/'+s.id,{method:'PATCH',body:{group_ids:ids}});subjects=subjects.map(x=>x.id===s.id?updated:x);message(status,'Топтар пәнге байланыстырылды.');});box.append(form);return box;
}
async function gradesPage(main){
  heading(main,'Бағалар журналы',staff()?'Бағалар: 0–100, NP — қатыспады. Бос мән бағаны өшіреді.':'Пән бойынша бағалар мен орташа нәтиже.');const filters=el('div','filters'),subject=select(filters,'Пән',subjects.map(s=>[s.id,s.name]),subjects[0]?.id),group=select(filters,'Топ',[]);main.append(filters);const status=note(main),body=el('div','stack');main.append(body);let ticket=0;
  function groupOptions(){group.replaceChildren();const s=subjects.find(s=>String(s.id)===subject.value);groups.filter(g=>s?.group_ids.includes(g.id)).forEach(g=>{const o=el('option','',g.name);o.value=g.id;group.append(o);});}
  async function load(){const serial=++ticket;body.replaceChildren();if(!subject.value||!group.value){empty(body,'Пәнге сәйкес топ жоқ.');return;}message(status,'Жүктелуде…');try{const data=await api('/gradebook?subject_id='+subject.value+'&group_id='+group.value);if(serial!==ticket)return;message(status,'');
    if(staff()){const details=el('details','card');details.append(el('summary','','Бағалау бағанын қосу'));const f=el('form');const title=field(f,'Атауы','title'),date=field(f,'Күні','date','date',dateKey(new Date())),week=field(f,'Апта (1–15)','week','number','1'),kind=field(f,'Түрі','kind','text','Зертханалық');title.maxLength=400;kind.maxLength=30;week.min=1;week.max=15;submit(f,'Бағалау қосу',async()=>{await api('/assessments',{method:'POST',body:{subject_id:Number(subject.value),group_id:Number(group.value),title:title.value,date:date.value,week:Number(week.value),kind:kind.value}});await load();});details.append(f);body.append(details);}
    if(!data.assessments.length)empty(body,'Бұл пәнде бағалау әлі жоқ.');
    data.assessments.forEach(a=>{
      const f=el('form','card');add(f,el('h2','',a.title),el('p','muted',prettyDate(a.date)+' · '+a.week+'-апта · '+(kinds[a.kind]||a.kind)),el('p','muted','0–100 орташаға кіреді. НП — қатыспады, орташаға кірмейді. Бос ұяшық — баға жоқ.'));
      const inputs=[];
      function gradeInput(input){input.maxLength=3;input.placeholder='0–100 / НП';input.pattern='NP|np|НП|нп|100|[1-9]?[0-9]';input.autocapitalize='characters';input.addEventListener('input',()=>input.setCustomValidity(''));}
      if(staff()){
        const bulk=el('div','grade-bulk'),all=el('input');gradeInput(all);all.setAttribute('aria-label','Барлығына баға');
        const apply=value=>inputs.forEach(([,input])=>{input.value=value;input.setCustomValidity('');});
        add(bulk,el('h3','','Бүкіл топқа'),all,add(el('div','row'),button('Қолдану',()=>{if(!all.checkValidity()){all.reportValidity();return;}apply(all.value.trim().toUpperCase().replace('NP','НП'));},'secondary'),button('Барлығына НП',()=>apply('НП'),'secondary'),button('Тазарту',()=>apply(''),'ghost')),el('p','meta','Өзгерістерді төмендегі «Бағаларды сақтау» батырмасымен сақтаңыз.'));f.append(bulk);
      }
      data.students.forEach(s=>{
        const existing=data.entries.find(e=>e.assessment_id===a.id&&e.student_id===s.id)?.value||'';
        if(staff()){
          const row=el('div','grade-row'),label=el('label','',s.full_name),input=el('input');gradeInput(input);input.value=existing.replace('NP','НП');input.setAttribute('aria-label',s.full_name+' бағасы');label.append(input);
          const np=button('НП',()=>{input.value='НП';input.setCustomValidity('');},'secondary np-button');np.setAttribute('aria-label',s.full_name+' — НП, қатыспады');add(row,label,np);f.append(row);inputs.push([s.id,input]);
        }else add(f,add(el('div','row spread'),el('span','',s.full_name),el('strong','',existing.replace('NP','НП')||'—')));
      });
      if(staff())submit(f,'Бағаларды сақтау',async n=>{
        const updated=await api('/assessments/'+a.id+'/grades',{method:'PUT',body:{version:a.version,entries:inputs.map(([id,input])=>({student_id:id,value:canonicalGrade(input.value)}))}});a.version=updated.version;message(n,'Бағалар сақталды.');
      });if(staff())f.append(deletePanel('Бағалау бағанын жою','«'+a.title+'» бағаны және оның барлық бағалары жойылады.',async()=>{await api('/assessments/'+a.id,{method:'DELETE'});await load();}));body.append(f);
    });
    if(!staff()){data.averages.forEach(a=>body.append(add(el('section','card stack'),el('h2','','Орташа баға'),el('div','metric',a.average===null?'—':a.average.toFixed(1)),el('p','muted',a.graded_count+' баға · '+a.np_count+' NP'))));}
  }catch(e){if(e.name!=='AbortError')message(status,e.message,true);}}
  subject.onchange=()=>{groupOptions();load();};group.onchange=load;groupOptions();await load();
}
if(session) {api('/auth/me').then(user=>{saveSession({...session,user});route('home');}).catch(e=>{if(e.name!=='AbortError'){saveSession(null);auth(false,e.message);}});} else auth();

async function materialEditor(main, initial={}){
  if(!staff()){heading(main,'Қолжетімділік жоқ');return;}
  let savedId=initial.id||null;
  heading(main,savedId?'Материалды өңдеу':'Жаңа материал','Дәріс, тапсырма немесе қосымша файлдарды пәнге қосыңыз.');
  if(!subjects.length){empty(main,'Алдымен сізге пән тағайындалуы керек.');return;}
  const form=el('form','card editor-form'), subject=select(form,'Пән',subjects.map(s=>[s.id,s.name]),initial.subject_id||subjects[0].id);
  if(savedId)subject.disabled=true;
  const title=field(form,'Материал атауы','title','text',initial.title||'');title.maxLength=400;title.placeholder='Мысалы: 8-дәріс. Transformer архитектурасы';
  const options=el('div','editor-options');form.append(options);
  const section=select(options,'Бөлім',[['resource','Материалдар'],['assignment','Тапсырмалар']],initial.section||'resource');
  const kind=select(options,'Түрі',Object.entries(kinds),initial.kind||(initial.section==='assignment'?'lab':'lecture'));
  const week=select(options,'Апта',[['','Жалпы материал'],...Array.from({length:15},(_,i)=>[i+1,(i+1)+'-апта'])],initial.week||'');
  const deadline=field(form,'Тапсыру мерзімі (міндетті емес)','deadline','date',initial.deadline?.slice(0,10)||'',false);
  const description=field(form,'Сипаттама / тапсырма шарты','description','textarea',initial.description||'',false);description.maxLength=20000;
  const audience=el('fieldset','audience');audience.append(el('legend','','Кімге қолжетімді'));const groupChoices=el('div','stack');audience.append(groupChoices);form.append(audience);let checks=[];
  function drawGroups(){groupChoices.replaceChildren();checks=[];const sub=subjects.find(s=>String(s.id)===subject.value);const allowed=groups.filter(g=>sub.group_ids.includes(g.id));allowed.forEach(g=>{const label=el('label','checkrow'),c=el('input');c.type='checkbox';c.checked=!initial.group_ids?.length||initial.group_ids.includes(g.id);add(label,c,el('span','',g.name));groupChoices.append(label);checks.push([g.id,c]);});if(!allowed.length)empty(groupChoices,'Пәнге топ әлі байланыстырылмаған.');}
  subject.onchange=drawGroups;drawGroups();
  const upload=el('div','upload-zone');add(upload,el('span','upload-symbol','↑'),el('h3','','Файлдарды қосу'),el('p','muted','PDF, Word, презентация, мәтін, фото және басқа файлдар. Әр файл — 200 МБ дейін.'));
  const files=field(upload,'Құрылғыдан таңдау','material_files','file','',false);files.multiple=true;
  const selected=el('div','selected-files');files.addEventListener('change',()=>{selected.replaceChildren();[...files.files].forEach(f=>selected.append(el('div','selected-file',f.name+' · '+Math.max(1,Math.round(f.size/1024))+' КБ')));});upload.append(selected);form.append(upload);
  if(initial.files?.length){const existing=add(el('section','stack'),el('h3','','Қосылған файлдар'));fileButtons(existing,initial.files,false,removeFile);async function removeFile(file){await api('/files/'+file.id,{method:'DELETE'});initial.files=initial.files.filter(f=>f.id!==file.id);existing.replaceChildren(el('h3','','Қосылған файлдар'));fileButtons(existing,initial.files,false,removeFile);}form.append(existing);}
  const label=el('label','checkrow'),published=el('input');published.type='checkbox';published.checked=initial.published!==false;add(label,published,el('span','','Студенттерге жариялау'));form.append(label);
  submit(form,'Сақтау және файлдарды жүктеу',async status=>{
    const selection=[...files.files];if(selection.some(f=>f.size>200*1024*1024))throw new Error('Әр файл көлемі 200 МБ-тан аспауы керек.');
    const selectedGroups=checks.filter(([,c])=>c.checked).map(([id])=>id);if(checks.length&&!selectedGroups.length)throw new Error('Кемінде бір топ таңдаңыз.');
    const values={subject_id:Number(subject.value),title:title.value,description:description.value,kind:kind.value,section:section.value,week:week.value?Number(week.value):null,group_ids:selectedGroups,deadline:deadline.value?deadline.value+'T23:59:00+05:00':null};
    const controls=[...form.querySelectorAll('input,select,textarea')];controls.forEach(c=>c.disabled=true);
    let completed=0;
    try{
      if(!savedId){const created=await api('/materials',{method:'POST',body:{...values,published:false}});savedId=created.id;}
      else await api('/materials/'+savedId,{method:'PATCH',body:values});
      for(const file of selection){message(status,'Файл жүктелуде: '+file.name);const data=new FormData();data.append('file',file);await api('/materials/'+savedId+'/files',{method:'POST',body:data});completed++;}
      const result=await api('/materials/'+savedId,{method:'PATCH',body:{published:published.checked}});
      files.value='';selected.replaceChildren();result.subject_name=subjects.find(s=>s.id===result.subject_id)?.name;
      await route('detail',result);
    }catch(e){
      files.value='';selected.replaceChildren();
      throw new Error((savedId?'Материал сақталды. '+completed+' файл жүктелді. Қалған файлдарды қайта таңдаңыз. ':'')+e.message);
    }finally{controls.forEach(c=>c.disabled=false);if(savedId)subject.disabled=true;}
  });
  form.append(button('Артқа',()=>route(initial.section==='assignment'?'tasks':'materials',Number(subject.value)),'ghost'));main.append(form);
}

function canonicalGrade(value){const v=value.trim().toUpperCase();return v==='НП'?'NP':v||null;}

function deletePanel(title,description,action){
  const panel=el('details','delete-panel');panel.append(el('summary','',title));
  const content=add(el('div','stack'),el('p','muted',description)),label=el('label','checkrow'),confirm=el('input');confirm.type='checkbox';add(label,confirm,el('span','','Жоюды растаймын'));content.append(label);
  const status=note(content),remove=button('Біржола жою',async()=>{remove.disabled=true;confirm.disabled=true;message(status,'');try{await action();}catch(e){if(e.name!=='AbortError')message(status,e.message,true);}finally{confirm.disabled=false;remove.disabled=!confirm.checked;}},'danger');remove.disabled=true;confirm.onchange=()=>{remove.disabled=!confirm.checked;};content.append(remove);panel.append(content);return panel;
}

function isAdmin(){return session?.user.role==='admin';}
function adminShortcuts(){
  return add(el('section','card admin-accent stack'),el('div','eyebrow','Әкімші кеңістігі'),el('h2','','Оқуды ұйымдастыру'),el('p','muted','Аккаунттар, пәндер және сабақ кестесі.'),add(el('div','row'),button('Аккаунттар',()=>route('admin')),button('Пәндер',()=>route('subjects'),'secondary'),button('Топтар',()=>route('groups'),'secondary'),button('+ Сабақ',()=>route('lessonEditor'),'ghost')));
}
function adminGuard(main){if(isAdmin())return true;heading(main,'Қолжетімділік жоқ','Бұл бөлім әкімшіге арналған.');return false;}
async function adminPage(main){
  if(!adminGuard(main))return;
  heading(main,'Аккаунттарды басқару','Оқытушылар, студенттер және тіркелу өтінімдері.');
  const rows=await api('/admin/users');
  const metrics=el('div','admin-metrics');
  ['teacher','student','admin'].forEach(role=>metrics.append(add(el('section','card stack'),el('div','metric',String(rows.filter(u=>u.role===role).length)),el('span','muted',roles[role]))));main.append(metrics);
  main.append(add(el('div','row'),button('+ Оқытушы',()=>route('userEditor',{role:'teacher'})),button('+ Студент',()=>route('userEditor',{role:'student'}),'secondary'),button('Топтар',()=>route('groups'),'ghost')));
  const filters=el('div','filters'),q=field(filters,'Іздеу','user_query','search','',false),role=select(filters,'Рөл',[['','Барлығы'],...Object.entries(roles)]),group=select(filters,'Топ',[['','Барлық топ'],...groups.map(g=>[g.id,g.name])]);q.placeholder='Аты-жөні немесе логин';main.append(filters);
  const list=el('div','grid');main.append(list);
  function draw(){
    list.replaceChildren();const query=q.value.trim().toLocaleLowerCase();
    const visible=rows.filter(u=>(!role.value||u.role===role.value)&&(!group.value||String(u.group_id)===group.value)&&(!query||(u.full_name+' '+u.username).toLocaleLowerCase().includes(query)));
    visible.forEach(u=>{const card=add(el('article','card stack'),add(el('div','row'),el('span','pill',roles[u.role]),!u.approved?el('span','pill draft','Мақұлдауды күтеді'):null,!u.active?el('span','pill draft','Өшірілген'):null),el('h2','',u.full_name),el('p','muted',u.username+(u.group_name?' · '+u.group_name:'')),button('Аккаунтты өңдеу',()=>route('userEditor',u),'secondary'));list.append(card);});
    if(!visible.length)empty(list,'Сүзгіге сәйкес аккаунт табылмады.');
  }q.oninput=draw;role.onchange=draw;group.onchange=draw;draw();
}
async function userEditor(main,initial={role:'teacher'}){
  if(!adminGuard(main))return;
  const editing=!!initial.id;
  heading(main,editing?'Аккаунтты басқару':'Жаңа аккаунт',editing?initial.full_name:'Аккаунт бірден белсенді болады. Құпиясөзді иесіне беріңіз.');
  const form=el('form','card editor-form');let full,username,password,confirm;
  if(!editing){full=field(form,'Аты-жөні','full_name');full.maxLength=200;username=field(form,'Логин','username');username.minLength=3;username.maxLength=80;username.autocapitalize='none';username.spellcheck=false;password=field(form,'Құпиясөз (кемінде 8 таңба)','password','password');password.minLength=8;confirm=field(form,'Құпиясөзді қайталау','confirm_password','password');confirm.minLength=8;}
  else form.append(el('p','muted','Логин: '+initial.username));
  const role=select(form,'Рөл',editing?Object.entries(roles):[['teacher','Оқытушы'],['student','Студент']],initial.role);
  const group=select(form,'Топ',[['','Топ таңдалмаған'],...groups.map(g=>[g.id,g.name])],initial.group_id||'');
  function roleChanged(){group.parentElement.hidden=role.value!=='student';}role.onchange=roleChanged;roleChanged();
  let active;if(editing){const label=el('label','checkrow');active=el('input');active.type='checkbox';active.checked=initial.active;add(label,active,el('span','','Аккаунт белсенді'));form.append(label);if(initial.id===session.user.id){role.disabled=true;active.disabled=true;}}
  submit(form,editing?'Өзгерістерді сақтау':'Аккаунт ашу',async status=>{
    if(!editing&&password.value!==confirm.value)throw new Error('Құпиясөздер сәйкес емес.');
    const values={role:role.value,group_id:role.value==='student'&&group.value?Number(group.value):null};
    if(editing){values.active=active.checked;await api('/admin/users/'+initial.id,{method:'PATCH',body:values});await route('admin');}
    else{await api('/admin/users',{method:'POST',body:{...values,full_name:full.value,username:username.value,password:password.value}});password.value='';confirm.value='';await route('admin');}
  });main.append(form);
  if(editing&&!initial.approved){const approve=el('form','card');add(approve,el('h2','','Тіркелу өтінімі'),el('p','muted','Мақұлданған аккаунт жүйеге кіре алады.'));submit(approve,'Өтінімді мақұлдау',async()=>{await api('/admin/users/'+initial.id+'/approve',{method:'POST',body:{}});await route('admin');});main.append(approve);}
  if(editing&&initial.active&&initial.approved){
    const details=el('details','card');details.append(el('summary','','Құпиясөзді қалпына келтіру'));
    const reset=el('form');reset.append(el('p','muted','Жаңа құпиясөзді аккаунт иесіне беріңіз. Ол барлық құрылғыда қайта кіреді.'));
    const fresh=field(reset,'Жаңа құпиясөз (кемінде 8 таңба)','new_password','password'),again=field(reset,'Құпиясөзді қайталау','repeat_password','password');fresh.minLength=8;again.minLength=8;
    submit(reset,'Жаңа құпиясөз орнату',async status=>{
      if(fresh.value!==again.value)throw new Error('Құпиясөздер сәйкес емес.');
      const result=await api('/admin/users/'+initial.id+'/reset',{method:'POST',body:{}});
      await api('/auth/reset',{method:'POST',public:true,body:{username:initial.username,code:result.code,new_password:fresh.value}});
      fresh.value='';again.value='';
      if(initial.id===session.user.id){saveSession(null);auth(false,'Құпиясөз өзгерді. Қайта кіріңіз.');}
      else message(status,'Құпиясөз өзгертілді. Аккаунт иесі жаңа құпиясөзбен кіре алады.');
    });details.append(reset);main.append(details);
  }
  main.append(button('← Аккаунттар',()=>route('admin'),'ghost back'));
}
function choices(parent,label,rows,selected){
  const box=el('fieldset','audience stack');box.append(el('legend','',label));const result=[];
  rows.forEach(([id,name])=>{const c=el('input');c.type='checkbox';c.checked=selected.includes(id);box.append(add(el('label','checkrow'),c,el('span','',name)));result.push([id,c]);});if(!rows.length)empty(box,'Тізім әзірге бос.');parent.append(box);return()=>result.filter(([,c])=>c.checked).map(([id])=>id);
}
async function subjectEditor(main,initial={}){
  if(!adminGuard(main))return;
  heading(main,initial.id?'Пәнді өңдеу':'Жаңа пән','Оқытушылар мен топтарды пәнге тағайындаңыз.');
  const teachers=(await api('/admin/users')).filter(u=>u.role==='teacher'&&u.active&&u.approved);
  const form=el('form','card editor-form'),name=field(form,'Пәннің толық атауы','name','text',initial.name||''),code=field(form,'Пән коды','code','text',initial.code||''),teacherName=field(form,'Оқытушының көрсетілетін аты-жөні','teacher_name','text',initial.teacher_name||''),description=field(form,'Сипаттама','description','textarea',initial.description||'',false);
  name.maxLength=300;code.maxLength=80;teacherName.maxLength=200;description.maxLength=20000;
  const teacherIds=choices(form,'Оқытушылар',teachers.map(t=>[t.id,t.full_name]),initial.teacher_ids||[]),groupIds=choices(form,'Топтар',groups.map(g=>[g.id,g.name]),initial.group_ids||[]);
  const selectedTeachersAtOpen=JSON.stringify(teacherIds());
  const unavailable=(initial.teacher_ids||[]).filter(id=>!teachers.some(t=>t.id===id));
  if(unavailable.length)form.append(el('p','notice','Бұл пәнде тізімде көрсетілмеген '+unavailable.length+' оқытушы байланысы бар. Оқытушылар таңдауын өзгертпесеңіз, олар сақталады.'));
  const reassignment=el('label','checkrow'),acceptReassignment=el('input');acceptReassignment.type='checkbox';add(reassignment,acceptReassignment,el('span','','Оқытушылардың бұрынғы байланысын таңдалған тізіммен ауыстыруды растаймын.'));reassignment.hidden=true;form.append(reassignment);
  let lastTeacherSelection=selectedTeachersAtOpen;
  form.addEventListener('change',()=>{const selection=JSON.stringify(teacherIds());if(selection!==lastTeacherSelection){acceptReassignment.checked=false;lastTeacherSelection=selection;}reassignment.hidden=!initial.id||selection===selectedTeachersAtOpen;});
  if(!teachers.length)form.append(button('+ Оқытушы қосу',()=>route('userEditor',{role:'teacher'}),'ghost'));
  form.append(el('p','muted','Таңдалған оқытушылар пәнді жүргізеді. Студенттерге материалдар өз тобы арқылы ашылады.'));
  submit(form,'Пәнді сақтау',async()=>{const changed=JSON.stringify(teacherIds())!==selectedTeachersAtOpen;if(initial.id&&changed&&!acceptReassignment.checked)throw new Error('Оқытушылар байланысын ауыстыруды растаңыз.');const body={name:name.value,code:code.value,teacher_name:teacherName.value,description:description.value,group_ids:groupIds()};if(!initial.id||changed)body.teacher_ids=teacherIds();await api('/subjects'+(initial.id?'/'+initial.id:''),{method:initial.id?'PATCH':'POST',body});await route('subjects');});main.append(form);main.append(button('← Пәндер',()=>route('subjects'),'ghost back'));
}
async function lessonEditor(main,initial={}){
  if(!adminGuard(main))return;
  heading(main,initial.id?'Сабақты өңдеу':'Сабақ жоспарлау','Кесте оқытушыға және таңдалған топ студенттеріне көрінеді.');
  const teachers=(await api('/admin/users')).filter(u=>u.role==='teacher'&&u.active&&u.approved);
  if(!subjects.length){empty(main,'Алдымен пән құрыңыз және оған оқытушы мен топты тағайындаңыз.');main.append(button('+ Пән қосу',()=>route('subjectEditor')));return;}
  const form=el('form','card editor-form'),subject=select(form,'Пән',subjects.map(s=>[s.id,s.name]),initial.subject_id||subjects[0].id),teacher=select(form,'Оқытушы',[]),group=select(form,'Топ',[]);
  const hint=note(form);function fill(){const s=subjects.find(s=>String(s.id)===subject.value);teacher.replaceChildren();group.replaceChildren();teachers.filter(t=>s?.teacher_ids.includes(t.id)).forEach(t=>{const o=el('option','',t.full_name);o.value=t.id;teacher.append(o);});groups.filter(g=>s?.group_ids.includes(g.id)).forEach(g=>{const o=el('option','',g.name);o.value=g.id;group.append(o);});message(hint,!teacher.value||!group.value?'Бұл пәнге оқытушы мен топ тағайындаңыз.':'');}subject.onchange=fill;fill();if(initial.teacher_id)teacher.value=initial.teacher_id;if(initial.group_id)group.value=initial.group_id;
  const options=el('div','editor-options');form.append(options);const date=field(options,'Күні','date','date',initial.date||dateKey(new Date())),start=field(options,'Басталуы','start_time','time',initial.start_time||'09:00'),end=field(options,'Аяқталуы','end_time','time',initial.end_time||'09:50');
  const room=field(form,'Аудитория / онлайн','room','text',initial.room||''),kind=field(form,'Сабақ түрі','kind','text',kinds[initial.kind]||initial.kind||'Дәріс'),week=field(form,'Апта (1–15)','week','number',initial.week||1);room.maxLength=120;kind.maxLength=30;week.min=1;week.max=15;week.step=1;
  let repeat;if(!initial.id){repeat=field(form,'Апта сайын қайталау (сабақ саны)','repeat_weeks','number',1);repeat.min=1;repeat.max=15;repeat.step=1;form.append(el('p','muted','1 — тек осы күн. Қайталанатын сабақтар 15-аптадан аспауы керек.'));}
  submit(form,'Кестені сақтау',async()=>{if(!teacher.value||!group.value)throw new Error('Пәнге оқытушы мен топты тағайындаңыз.');if(start.value>=end.value)throw new Error('Аяқталу уақыты басталу уақытынан кейін болуы керек.');if(repeat&&Number(week.value)+Number(repeat.value)-1>15)throw new Error('Қайталану 15-аптадан асып кетті.');const body={subject_id:Number(subject.value),teacher_id:Number(teacher.value),group_id:Number(group.value),date:date.value,start_time:start.value,end_time:end.value,room:room.value,kind:kind.value,week:Number(week.value)};if(repeat)body.repeat_weeks=Number(repeat.value);await api('/schedule'+(initial.id?'/'+initial.id:''),{method:initial.id?'PATCH':'POST',body});await route('schedule',date.value);});main.append(form);
  if(initial.id){const details=el('details','card');details.append(el('summary','','Осы сабақты жою'));const remove=el('form');remove.append(el('p','muted',prettyDate(initial.date)+' · '+initial.start_time+' · '+initial.subject_name+'. Тек осы сабақ жойылады.'));submit(remove,'Сабақты жою',async()=>{await api('/schedule/'+initial.id,{method:'DELETE'});await route('schedule',initial.date);});remove.querySelector('button').className='danger';details.append(remove);main.append(details);}
  main.append(button('← Күнтізбе',()=>route('schedule',date.value),'ghost back'));
}

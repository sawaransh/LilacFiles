const $ = s => document.querySelector(s);
const root = document.documentElement;
function theme(dark) {
  root.classList.toggle('dark',dark);
  $('#theme').setAttribute('aria-label', dark?'Switch to light mode':'Switch to dark mode');
  $('#theme path').setAttribute('d',dark?'M17 12a5 5 0 1 1-10 0 5 5 0 0 1 10 0M12 1v2m0 18v2M1 12h2m18 0h2M4 4l2 2m12 12 2 2M4 20l2-2M18 6l2-2':'M21 13a9 9 0 1 1-10-10 7.7 7.7 0 0 0 10 10Z');
}
theme(matchMedia('(prefers-color-scheme:dark)').matches);
$('#theme').onclick=()=>theme(!root.classList.contains('dark'));

// Layered ridgelines use a fixed seed so the landscape stays still across visits.
let seed=17;
const random=()=> (seed=seed*16807%2147483647)/2147483647;
let forest='';
for(const [tone,base,depth,spacing,height] of [['pine',423,126,6,40],['wood',475,151,11,88],['front',535,134,17,131]]){
  let path='M-20 560',trees='';
  for(let x=-20;x<1640;x+=spacing){
    const side=Math.abs(x-750)/830;
    const y=base-depth*side*side+15*Math.sin(x/123+height)+random()*7;
    path+='L'+x+' '+Math.round(y);
    const h=height*(.24+random()*.85)*(.23+side**2);
    const w=h*.23;
    trees+='M'+(x-w)+' '+(Math.round(y)+5);
    for(let i=0;i<5;i++) trees+='l'+w*.37+' -'+h*.22+'l-'+w*.17+' '+h*.02;
    for(let i=0;i<5;i++) trees+='l'+w*.37+' '+h*.22+'l-'+w*.17+' -'+h*.02;
    trees+="Z";
  }
  forest+='<path fill="var(--'+tone+')" d="'+path+'L1640 560Z'+trees+'"/>';
}
$('#forest').innerHTML=forest;
for(const [x,y,size] of [[10,18,34],[5,24,15],[87,57,28],[94,53,15],[92,8,20]]){
  const star=document.createElement('span');
  star.className='spark';star.textContent='✦';star.setAttribute('aria-hidden','true');
  star.style.cssText='left:'+x+'%;top:'+y+'%;font-size:'+size+'px;animation-delay:-'+random()*4+'s';
  $('.art').append(star);
}
for(const [id,label] of Object.entries({browse:'Browse',lightgrid:'Folder tabs',duplicates:'Duplicates',tags:'File tags',rename:'Batch rename',reader:'PDF reader',settings:'Settings',navigation:'Navigation'})){
  const button=document.createElement('button');
  button.textContent=label;
  button.setAttribute('aria-pressed',id==='browse');
  button.onclick=()=>{
    $('.tabs [aria-pressed=true]').setAttribute('aria-pressed','false');
    button.setAttribute('aria-pressed','true');
    $('#preview').alt='Lilac Files — '+label;
    $('#full').href=$('#preview').src='screenshots/'+id+'.png';
    if(!matchMedia('(prefers-reduced-motion:reduce)').matches) $('#preview').animate([{opacity:.45,transform:'translateY(6px)'},{opacity:1,transform:'none'}],{duration:210});
  };
  $('.tabs').append(button);
}
fetch('https://api.github.com/repos/sawaransh/LilacFiles/releases/latest').then(r=>r.json()).then(data=>{
  const file=data.assets.find(a=>a.name.endsWith('.apk'));
  if(!file || !file.browser_download_url.startsWith('https://github.com/sawaransh/LilacFiles/releases/download/')) return;
  $('#version').textContent=data.tag_name;
  $('#size').textContent=Math.round(file.size/1024)+' KB';
  $('#apk').href=file.browser_download_url;
}).catch(()=>{}); // The signed release link in the HTML also works without the API.

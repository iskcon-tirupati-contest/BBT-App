'use strict';
const $=id=>document.getElementById(id);
const el=(tag,text)=>{const n=document.createElement(tag);if(text!==undefined)n.textContent=text;return n;};
let token='',actor='',role='',pending=null,busy=false;
let cache={locations:[],staff:[],books:[],shifts:[]};

function status(t){$('status').textContent=t||'';}
function rupees(paise){if(paise==null||paise==='')return '';return (Number(paise)/100).toFixed(2);}
function toPaise(rupeeStr){const n=Number(String(rupeeStr).trim());if(!Number.isFinite(n)||n<=0)throw new Error('Enter a positive price in rupees');return Math.round(n*100);}
function todayIST(){return new Date().toLocaleDateString('en-CA',{timeZone:'Asia/Kolkata'});}
function isoLocal(date,time){return `${date}T${time}:00+05:30`;}
function option(select,value,label){const o=el('option',label);o.value=value;select.append(o);}
function selectEl(name,items,getValue,getLabel,placeholder){const s=el('select');s.name=name;if(placeholder){const o=el('option',placeholder);o.value='';s.append(o);}for(const it of items)option(s,getValue(it),getLabel(it));return s;}
function stallLocations(){return cache.locations.filter(l=>l.kind==='stall').sort((a,b)=>a.name.localeCompare(b.name));}
function workersFor(locationId){return cache.staff.filter(s=>s.active&&['seller','stall_manager'].includes(s.role)&&(!locationId||(s.location_ids||[]).includes(locationId)));}

async function api(path,body){
  const r=await fetch('/api/'+path,{method:body===undefined?'GET':'POST',headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},...(body===undefined?{}:{body:JSON.stringify(body)})});
  const data=await r.json().catch(()=>({}));
  if(!r.ok){const e=new Error(r.status+' '+(Array.isArray(data.message)?data.message.join(', '):data.message||'Request failed'));e.status=r.status;throw e;}
  return data;
}
async function mutate(path,body){
  if(busy)throw Error('Request in progress');
  if(pending)throw Error('Resolve pending request first');
  body={...body,requestId:crypto.randomUUID()};
  pending={actor,path,body};sessionStorage.setItem('bbtPending',JSON.stringify(pending));
  busy=true;
  try{const result=await api(path,body);pending=null;sessionStorage.removeItem('bbtPending');return result;}
  catch(e){if(e.status>=400&&e.status<500&&e.status!==401&&e.status!==429){pending=null;sessionStorage.removeItem('bbtPending');}throw e;}
  finally{busy=false;}
}
async function refreshCache(){
  const [locations,staff,books,shifts]=await Promise.all([api('locations'),api('staff'),api('books'),api('shifts')]);
  cache={locations,staff,books,shifts};
}

function table(rows,columns){
  const wrap=el('div');wrap.className='scroll';
  if(!rows.length){wrap.textContent='No records';return wrap;}
  const cols=columns||Object.keys(rows[0]).map(k=>({key:k,label:k}));
  const t=el('table'),h=el('tr');
  for(const c of cols)h.append(el('th',c.label));
  t.append(h);
  for(const row of rows){
    const tr=el('tr');
    for(const c of cols){
      const td=el('td');
      if(c.render)c.render(td,row);else td.textContent=row[c.key]==null?'':String(row[c.key]);
      tr.append(td);
    }
    t.append(tr);
  }
  wrap.append(t);return wrap;
}
function pendingBanner(reload){
  if(!pending)return null;
  const box=el('div');box.className='card';
  box.append(el('p','A previous operation is waiting to retry.'));
  const b=el('button','Retry pending operation');
  b.onclick=async()=>{if(busy||pending.actor!==actor)return;busy=true;try{await api(pending.path,pending.body);pending=null;sessionStorage.removeItem('bbtPending');status('Pending operation completed');reload();}catch(e){status(e.message);}finally{busy=false;}};
  box.append(b);return box;
}

async function pageDashboard(){
  const stock=await api('stock');
  const unpriced=cache.books.filter(b=>!(b.effective_price_paise>0));
  const stallUnpriced=unpriced.filter(b=>b.stall_qty>0);
  const units=stock.reduce((n,r)=>n+Number(r.quantity||0),0);
  const box=el('div');
  box.append(el('p',`Locations: ${cache.locations.length} · Active products: ${cache.books.length} · Employees: ${cache.staff.length}`));
  box.append(el('p',`Stock rows: ${stock.length} · Units on hand: ${units}`));
  const warn=el('p');warn.innerHTML=`Unpriced products: <strong>${unpriced.length}</strong> · Stall-stocked unpriced SKUs: <strong>${stallUnpriced.length}</strong>`;
  box.append(warn);
  box.append(el('p','Default incentive is 4% (400 bps) unless an employee override is set.'));
  return box;
}

async function pageEmployees(){
  const root=el('div');
  const help=el('p','Create employees and assign stalls. Leave incentive blank to use the default 4%.');help.className='help';root.append(help);

  const form=el('form');form.className='card';
  const row1=el('div');row1.className='row';
  const u=el('label','Username');const ui=el('input');ui.name='username';ui.required=true;u.append(ui);
  const d=el('label','Display name');const di=el('input');di.name='displayName';d.append(di);
  row1.append(u,d);form.append(row1);
  const row2=el('div');row2.className='row';
  const p=el('label','Password (12+ characters)');const pi=el('input');pi.type='password';pi.name='password';pi.required=true;pi.minLength=12;p.append(pi);
  const r=el('label','Role');const rs=el('select');rs.name='role';['seller','stall_manager','godown_manager','auditor'].forEach(v=>option(rs,v,v));r.append(rs);
  row2.append(p,r);form.append(row2);
  const row3=el('div');row3.className='row';
  const c=el('label','Employee code (optional)');const ci=el('input');ci.name='employeeCode';c.append(ci);
  const i=el('label','Incentive % override (optional)');const ii=el('input');ii.type='number';ii.min='0';ii.step='0.01';ii.placeholder='blank = default 4%';i.append(ii);
  row3.append(c,i);form.append(row3);
  form.append(el('label','Assign stalls'));
  const checks=el('div');checks.className='checks';
  for(const loc of stallLocations()){
    const lab=el('label');const cb=el('input');cb.type='checkbox';cb.value=loc.id;cb.name='stall';lab.append(cb,document.createTextNode(loc.name));checks.append(lab);
  }
  form.append(checks);
  const save=el('button','Create employee');form.append(save);
  form.onsubmit=async e=>{
    e.preventDefault();
    const locationIds=[...form.querySelectorAll('input[name=stall]:checked')].map(x=>x.value);
    if(!locationIds.length){status('Select at least one stall');return;}
    if(!confirm('Create this employee?'))return;
    const body={username:ui.value.trim(),password:pi.value,role:rs.value,locationIds,displayName:di.value.trim()||undefined,employeeCode:ci.value.trim()||undefined};
    if(ii.value!==''){const pct=Number(ii.value);if(!Number.isFinite(pct)||pct<0){status('Invalid incentive %');return;}body.incentiveRateBps=Math.round(pct*100);}
    save.disabled=true;
    try{const res=await api('staff',body);status('Employee created: '+res.username);await refreshCache();show('Employees','employees');}
    catch(err){status(err.message);}finally{save.disabled=false;}
  };
  root.append(form);

  root.append(el('h2','Set employee incentive override'));
  const inc=el('form');inc.className='card';
  const emp=el('label','Employee');const es=selectEl('staffId',cache.staff.filter(s=>['seller','stall_manager'].includes(s.role)),s=>s.id,s=>`${s.username}${s.display_name?' — '+s.display_name:''} (${s.incentive_rate_bps==null?'default 4%':(s.incentive_rate_bps/100)+'%'})`,'Select employee');emp.append(es);inc.append(emp);
  const rate=el('label','Incentive % (blank = use default 4%)');const ri=el('input');ri.type='number';ri.min='0';ri.step='0.01';rate.append(ri);inc.append(rate);
  const ib=el('button','Save incentive');inc.append(ib);
  inc.onsubmit=async e=>{
    e.preventDefault();if(!es.value)return;
    if(!confirm('Update incentive rate?'))return;
    const body={staffId:es.value,rateBps:ri.value===''?null:Math.round(Number(ri.value)*100)};
    ib.disabled=true;
    try{await mutate('staff/incentive-rate',body);status('Incentive updated');await refreshCache();show('Employees','employees');}
    catch(err){status(err.message);}finally{ib.disabled=false;}
  };
  root.append(inc);

  root.append(el('h2','Employees'));
  root.append(table(cache.staff,[
    {key:'username',label:'Username'},
    {key:'display_name',label:'Name'},
    {key:'role',label:'Role'},
    {key:'location_names',label:'Stalls',render:(td,row)=>{td.textContent=(row.location_names||[]).join(', ');}},
    {key:'incentive_rate_bps',label:'Incentive',render:(td,row)=>{td.textContent=row.incentive_rate_bps==null?'default 4%':`${row.incentive_rate_bps/100}%`;}},
    {key:'active',label:'Active'}
  ]));
  return root;
}

async function pageProducts(){
  const root=el('div');
  const help=el('p','Search by title or language. Filter unpriced items and set a standard selling price in rupees. Prices are never invented automatically.');help.className='help';root.append(help);

  const bar=el('div');bar.className='toolbar';
  const qLab=el('label','Search title / language / SKU');const q=el('input');q.placeholder='e.g. poster, Telugu, BTG';qLab.append(q);
  const fLab=el('label','Filter');const f=el('select');option(f,'all','All products');option(f,'unpriced','Unpriced only');option(f,'unpriced_stall','Unpriced with stall stock');option(f,'priced','Priced only');fLab.append(f);
  bar.append(qLab,fLab);root.append(bar);

  const list=el('div');root.append(list);
  function render(){
    const term=q.value.trim().toLowerCase();
    let rows=cache.books.slice();
    if(f.value==='unpriced')rows=rows.filter(b=>!(b.effective_price_paise>0));
    if(f.value==='unpriced_stall')rows=rows.filter(b=>!(b.effective_price_paise>0)&&b.stall_qty>0);
    if(f.value==='priced')rows=rows.filter(b=>b.effective_price_paise>0);
    if(term)rows=rows.filter(b=>`${b.title} ${b.language} ${b.sku}`.toLowerCase().includes(term));
    list.replaceChildren(table(rows,[
      {key:'title',label:'Title'},
      {key:'language',label:'Language'},
      {key:'sku',label:'SKU'},
      {key:'godown_qty',label:'Godown'},
      {key:'stall_qty',label:'Stalls'},
      {key:'effective_price_paise',label:'Price',render:(td,row)=>{
        if(row.effective_price_paise>0){const s=el('span',`₹${rupees(row.effective_price_paise)}`);s.className='badge ok';td.append(s);}
        else{const s=el('span','Unpriced');s.className='badge';td.append(s);}
      }},
      {key:'_set',label:'Set / update price (₹)',render:(td,row)=>{
        const wrap=el('div');wrap.style.display='flex';wrap.style.gap='6px';
        const inp=el('input');inp.className='price-input';inp.type='number';inp.min='0.01';inp.step='0.01';inp.placeholder=row.effective_price_paise>0?rupees(row.effective_price_paise):'';
        const btn=el('button','Save');btn.type='button';
        btn.onclick=async()=>{
          try{
            const paise=toPaise(inp.value);
            if(!confirm(`Set standard price for "${row.title}" (${row.language}) to ₹${rupees(paise)}?`))return;
            btn.disabled=true;
            await mutate('books/price',{bookId:row.id,pricePaise:paise,effectiveFrom:todayIST()});
            status(`Price saved for ${row.title}`);
            await refreshCache();render();
          }catch(err){status(err.message);}finally{btn.disabled=false;}
        };
        wrap.append(inp,btn);td.append(wrap);
      }}
    ]));
  }
  q.oninput=render;f.onchange=render;render();
  return root;
}

async function pageUnpricedReport(){
  const root=el('div');
  const help=el('p','Dedicated report of unpriced SKUs that currently have stall stock. Enter selling prices only when known — nothing is auto-filled.');help.className='help';root.append(help);
  const data=await api('reports/unpriced-stall-stock');
  const stallNames=[...new Set(data.flatMap(r=>Object.keys(r.stall_quantities||{})))].sort();
  const cols=[
    {key:'title',label:'Title'},
    {key:'language',label:'Language'},
    {key:'sku',label:'SKU'},
    {key:'godown_qty',label:'Godown qty'},
    ...stallNames.map(name=>({key:name,label:name,render:(td,row)=>{td.textContent=row.stall_quantities[name]||'';}})),
    {key:'selling_price_rupees',label:'Selling price (₹)',render:(td,row)=>{
      const wrap=el('div');wrap.style.display='flex';wrap.style.gap='6px';
      const inp=el('input');inp.className='price-input';inp.type='number';inp.min='0.01';inp.step='0.01';inp.placeholder='';
      const btn=el('button','Save');btn.type='button';
      btn.onclick=async()=>{
        try{
          const paise=toPaise(inp.value);
          if(!confirm(`Set ₹${rupees(paise)} for ${row.title} (${row.language})?`))return;
          btn.disabled=true;
          await mutate('books/price',{bookId:row.book_id,pricePaise:paise,effectiveFrom:todayIST()});
          status(`Price saved for ${row.title}`);
          show('Unpriced stall stock','unpriced');
        }catch(err){status(err.message);}finally{btn.disabled=false;}
      };
      wrap.append(inp,btn);td.append(wrap);
    }}
  ];
  root.append(el('p',`${data.length} unpriced stall-stocked SKUs`));
  root.append(table(data,cols));
  const dl=el('button','Download CSV template');dl.type='button';dl.className='secondary';
  dl.onclick=()=>{
    const header=['title','language','sku','godown_qty',...stallNames,'selling_price_rupees'];
    const lines=[header.join(',')];
    for(const r of data){
      lines.push([r.title,r.language,r.sku,r.godown_qty,...stallNames.map(n=>r.stall_quantities[n]||0),''].map(v=>`"${String(v).replaceAll('"','""')}"`).join(','));
    }
    const blob=new Blob([lines.join('\n')],{type:'text/csv'});
    const a=el('a');a.href=URL.createObjectURL(blob);a.download='bbt-unpriced-stall-stock.csv';a.click();
  };
  root.append(dl);
  return root;
}

async function pageShifts(){
  const root=el('div');
  const help=el('p','Create a scheduled shift, assign employees, then open it for selling. Close after counting cash and declared UPI.');help.className='help';root.append(help);

  // Create
  root.append(el('h2','Create shift'));
  const create=el('form');create.className='card';
  const row=el('div');row.className='row';
  const sl=el('label','Stall');const ss=selectEl('locationId',stallLocations(),l=>l.id,l=>l.name,'Select stall');sl.append(ss);
  const dl=el('label','Business date');const di=el('input');di.type='date';di.value=todayIST();di.required=true;dl.append(di);
  row.append(sl,dl);create.append(row);
  const row2=el('div');row2.className='row';
  const st=el('label','Start time');const sti=el('input');sti.type='time';sti.value='09:00';sti.required=true;st.append(sti);
  const et=el('label','End time');const eti=el('input');eti.type='time';eti.value='21:00';eti.required=true;et.append(eti);
  row2.append(st,et);create.append(row2);
  const cb=el('button','Create scheduled shift');create.append(cb);
  create.onsubmit=async e=>{
    e.preventDefault();if(!ss.value){status('Select a stall');return;}
    if(!confirm('Create this shift?'))return;
    cb.disabled=true;
    try{
      await mutate('shifts',{locationId:ss.value,businessDate:di.value,startsAt:isoLocal(di.value,sti.value),endsAt:isoLocal(di.value,eti.value)});
      status('Shift created');await refreshCache();show('Shifts','shifts');
    }catch(err){status(err.message);}finally{cb.disabled=false;}
  };
  root.append(create);

  // Assign
  root.append(el('h2','Assign employees'));
  const assign=el('form');assign.className='card';
  const scheduled=cache.shifts.filter(s=>s.status==='scheduled');
  const as=el('label','Scheduled shift');const ash=selectEl('shiftId',scheduled,s=>s.id,s=>`${s.location_name} · ${s.business_date} · ${s.status}`,'Select shift');as.append(ash);assign.append(as);
  const memberBox=el('div');memberBox.className='checks';assign.append(el('label','Employees assigned to this stall'));assign.append(memberBox);
  function fillMembers(){
    memberBox.replaceChildren();
    const shift=cache.shifts.find(s=>s.id===ash.value);
    const list=workersFor(shift?.location_id);
    if(!list.length){memberBox.textContent='No sellers/managers assigned to this stall yet.';return;}
    for(const w of list){
      const lab=el('label');const cbx=el('input');cbx.type='checkbox';cbx.value=w.id;cbx.name='worker';
      if((shift?.member_ids||[]).includes(w.id))cbx.checked=true;
      lab.append(cbx,document.createTextNode(`${w.username}${w.display_name?' — '+w.display_name:''}`));memberBox.append(lab);
    }
  }
  ash.onchange=fillMembers;fillMembers();
  const ab=el('button','Save assignment');assign.append(ab);
  assign.onsubmit=async e=>{
    e.preventDefault();if(!ash.value)return;
    const staffIds=[...assign.querySelectorAll('input[name=worker]:checked')].map(x=>x.value);
    if(!staffIds.length){status('Select at least one employee');return;}
    if(!confirm('Save shift members?'))return;
    ab.disabled=true;
    try{await mutate('shifts/members',{shiftId:ash.value,staffIds});status('Workers assigned');await refreshCache();show('Shifts','shifts');}
    catch(err){status(err.message);}finally{ab.disabled=false;}
  };
  root.append(assign);

  // Open
  root.append(el('h2','Open shift'));
  const open=el('form');open.className='card';
  const os=el('label','Scheduled shift');const osh=selectEl('shiftId',scheduled,s=>s.id,s=>`${s.location_name} · ${s.business_date} · members: ${(s.member_usernames||[]).join(', ')||'none'}`,'Select shift');os.append(osh);open.append(os);
  const ob=el('button','Open shift');open.append(ob);
  open.onsubmit=async e=>{
    e.preventDefault();if(!osh.value)return;
    if(!confirm('Open this shift for selling?'))return;
    ob.disabled=true;
    try{await mutate('shifts/open',{shiftId:osh.value});status('Shift opened');await refreshCache();show('Shifts','shifts');}
    catch(err){status(err.message);}finally{ob.disabled=false;}
  };
  root.append(open);

  // Close
  root.append(el('h2','Close shift'));
  const openShifts=cache.shifts.filter(s=>s.status==='open');
  const close=el('form');close.className='card';
  const cs=el('label','Open shift');const csh=selectEl('shiftId',openShifts,s=>s.id,s=>`${s.location_name} · ${s.business_date}`,'Select shift');cs.append(csh);close.append(cs);
  const crow=el('div');crow.className='row';
  const cash=el('label','Counted cash (₹)');const cashI=el('input');cashI.type='number';cashI.min='0';cashI.step='0.01';cashI.required=true;cashI.value='0';cash.append(cashI);
  const upi=el('label','Declared UPI / PhonePe (₹)');const upiI=el('input');upiI.type='number';upiI.min='0';upiI.step='0.01';upiI.required=true;upiI.value='0';upi.append(upiI);
  crow.append(cash,upi);close.append(crow);
  const clb=el('button','Close shift');close.append(clb);
  close.onsubmit=async e=>{
    e.preventDefault();if(!csh.value)return;
    if(!confirm('Close this shift?'))return;
    clb.disabled=true;
    try{
      await mutate('shifts/close',{shiftId:csh.value,countedCashPaise:Math.round(Number(cashI.value)*100),declaredUpiPaise:Math.round(Number(upiI.value)*100)});
      status('Shift closed');await refreshCache();show('Shifts','shifts');
    }catch(err){status(err.message);}finally{clb.disabled=false;}
  };
  root.append(close);

  root.append(el('h2','Recent shifts'));
  root.append(table(cache.shifts.slice(0,100),[
    {key:'location_name',label:'Stall'},
    {key:'business_date',label:'Date'},
    {key:'status',label:'Status'},
    {key:'starts_at',label:'Starts'},
    {key:'ends_at',label:'Ends'},
    {key:'member_usernames',label:'Members',render:(td,row)=>{td.textContent=(row.member_usernames||[]).join(', ');}},
    {key:'rate_bps',label:'Shift rate bps'}
  ]));
  return root;
}

async function pageStock(){
  const rows=await api('stock');
  return table(rows.map(r=>({location_id:r.location_id,sku:r.sku,title:r.title,language:r.language,quantity:r.quantity,book_price_paise:r.price_paise})),[
    {key:'sku',label:'SKU'},{key:'title',label:'Title'},{key:'language',label:'Language'},{key:'quantity',label:'Qty'},{key:'location_id',label:'Location ID'},{key:'book_price_paise',label:'Book price paise'}
  ]);
}

// Online shop orders (website): pack, ship with tracking, deliver; admin can cancel (books go back), retry, mark refunded.
let shopFilter='open';
async function pageOnlineOrders(){
  const root=el('div');
  const s=await api('shop/admin/summary');
  const tiles=el('div');tiles.className='scroll';
  tiles.textContent=`To pack: ${s.to_pack} · To ship: ${s.to_ship} · In transit: ${s.in_transit} · Needs review: ${s.needs_review} · Refund due: ${s.refund_due} · Today: ₹${rupees(s.today_paise)} (${s.today_orders} orders) · This month: ₹${rupees(s.month_paise)} · Payments: ${s.payments}`;
  root.append(tiles);
  const bar=el('div');
  for(const [k,l] of [['open','To do'],['paid','To pack'],['packed','To ship'],['shipped','Shipped'],['delivered','Delivered'],['needs_review','Needs review'],['refund_due','Refund due'],['pending_payment','Awaiting payment'],['cancelled','Cancelled'],['all','All']]){
    const b=el('button',l);b.type='button';if(k===shopFilter)b.style.fontWeight='bold';
    b.onclick=()=>{shopFilter=k;show('Online orders','online');};bar.append(b);
  }
  root.append(bar);
  const rows=await api('shop/admin/orders?status='+encodeURIComponent(shopFilter));
  const detail=el('div');
  root.append(table(rows.map(r=>({...r,total:'₹'+rupees(r.total_paise),placed:new Date(r.created_at).toLocaleString('en-IN')})),[
    {key:'order_no',label:'Order',render:(td,row)=>{const b=el('button',row.order_no);b.type='button';b.onclick=()=>openOrder(row.id,detail);td.append(b);}},
    {key:'status',label:'Status'},{key:'customer_name',label:'Customer'},{key:'phone',label:'Mobile'},{key:'city',label:'City'},
    {key:'items',label:'Books'},{key:'total',label:'Total'},{key:'placed',label:'Placed'},{key:'tracking_no',label:'Tracking'},
    {key:'review_reason',label:'Note',render:(td,row)=>{td.textContent=(row.refund_due?'REFUND DUE. ':'')+(row.review_reason||'');}}
  ]));
  root.append(detail);
  return root;
}
async function openOrder(id,box){
  const o=await api('shop/admin/orders/'+id);
  box.replaceChildren(el('h2',`Order ${o.order_no} · ${o.status}${o.refund_due?' · REFUND DUE':''}`));
  const addr=[o.customer_name,o.address_line1,o.address_line2,`${o.city}, ${o.state} ${o.pincode}`,`Mobile ${o.phone}`,o.email].filter(Boolean).join('\n');
  const pre=el('pre',addr);box.append(pre);
  if(o.customer_note)box.append(el('p','Customer note: '+o.customer_note));
  if(o.review_reason)box.append(el('p','Review: '+o.review_reason));
  box.append(el('p',`Ships from ${o.location_name} · Subtotal ₹${rupees(o.subtotal_paise)} + delivery ₹${rupees(o.shipping_paise)} = ₹${rupees(o.total_paise)} · Razorpay ${o.razorpay_payment_id||'not paid'}`));
  box.append(table(o.lines.map(l=>({title:l.title,language:l.language,qty:l.quantity,price:'₹'+rupees(l.price_paise)})),[{key:'title',label:'Title'},{key:'language',label:'Language'},{key:'qty',label:'Qty'},{key:'price',label:'Price'}]));
  const act=async(action,extra={})=>{try{await mutate('shop/admin/orders/action',{orderId:id,action,...extra});status(`Order ${o.order_no}: ${action} done`);show('Online orders','online');}catch(e){status(e.message);}};
  const btn=(label,f)=>{const b=el('button',label);b.type='button';b.onclick=f;box.append(b);};
  if(o.status==='paid')btn('Mark packed',()=>act('pack'));
  if(['paid','packed'].includes(o.status)){
    const f=el('form');f.innerHTML='<label>Courier<input name="courier" value="India Post" required></label><label>Tracking number<input name="tracking" required></label><button>Mark shipped</button>';
    f.onsubmit=e=>{e.preventDefault();act('ship',{courier:f.courier.value.trim(),trackingNo:f.tracking.value.trim()});};box.append(f);
  }
  if(o.status==='shipped')btn('Mark delivered',()=>act('deliver'));
  if(role==='super_admin'){
    if(o.status==='needs_review')btn('Retry (take stock now)',()=>act('retry'));
    if(['pending_payment','paid','packed','needs_review','expired'].includes(o.status))btn('Cancel order',()=>{if(confirm(`Cancel ${o.order_no}? Books go back to stock${o.paid_at?' and a refund will be marked due':''}.`))act('cancel');});
    if(o.refund_due)btn('Refund done in Razorpay',()=>act('refunded'));
  }
  box.scrollIntoView({behavior:'smooth'});
}

const pages=[
  ['Dashboard','dashboard'],
  ['Online orders','online'],
  ['Employees','employees'],
  ['Products & prices','products'],
  ['Unpriced stall stock','unpriced'],
  ['Shifts','shifts'],
  ['Stock','stock']
];

async function show(label,path){
  $('heading').textContent=label;
  const p=$('panel');p.replaceChildren();
  const banner=pendingBanner(()=>show(label,path));if(banner)p.append(banner);
  try{
    let node;
    if(path==='dashboard')node=await pageDashboard();
    else if(path==='employees')node=await pageEmployees();
    else if(path==='products')node=await pageProducts();
    else if(path==='unpriced')node=await pageUnpricedReport();
    else if(path==='shifts')node=await pageShifts();
    else if(path==='stock')node=await pageStock();
    else if(path==='online')node=await pageOnlineOrders();
    else node=el('p','Unknown page');
    if($('heading').textContent===label)p.append(node);
  }catch(e){status(e.message);}
}

$('loginForm').onsubmit=async e=>{
  e.preventDefault();
  try{
    const f=new FormData(e.target);
    const r=await api('auth/login',{username:f.get('username'),password:f.get('password')});
    token=r.token;actor=r.id;role=r.role;
    pending=JSON.parse(sessionStorage.getItem('bbtPending')||'null');
    if(pending&&pending.actor!==actor){token='';throw Error('Pending request belongs to another employee');}
    e.target.reset();$('login').hidden=true;$('app').hidden=false;
    $('nav').replaceChildren();
    for(const [label,path] of pages){const b=el('button',label);b.type='button';b.onclick=()=>show(label,path);$('nav').append(b);}
    status('Signed in');
    await refreshCache();
    show('Dashboard','dashboard');
  }catch(err){status(err.message);}
};
$('logout').onclick=async()=>{
  if(pending||busy){status('Resolve pending operation before logout');return;}
  try{await api('auth/logout',{});}catch(e){status(e.message);}
  finally{token='';actor='';$('app').hidden=true;$('login').hidden=false;status('');}
};

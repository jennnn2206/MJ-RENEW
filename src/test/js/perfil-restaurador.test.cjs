const {test,before,after}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(process.env.MJRENEW_PLAYWRIGHT_MODULE||'playwright');
const root=path.resolve(__dirname,'../../..'),resources=path.join(root,'src/main/resources');
const id='10000000-0000-4000-8000-000000000001',fotoId='10000000-0000-4000-8000-000000000002';
let browser;
before(async()=>{browser=await chromium.launch({headless:true,...(process.env.MJRENEW_BROWSER_EXECUTABLE?{executablePath:process.env.MJRENEW_BROWSER_EXECUTABLE}:{channel:'msedge'})});});
after(async()=>browser?.close());
function html(nombre){
 let source=fs.readFileSync(path.join(resources,'templates/pages',nombre+'.html'),'utf8');
 source=source.replace(/<div th:replace="~\{fragmentos\/([\w-]+) :: [^"]+\}"><\/div>/g,(_,fragmento)=>{
  const f=fs.readFileSync(path.join(resources,'templates/fragmentos',fragmento+'.html'),'utf8');return f.slice(f.indexOf('<body>')+6,f.lastIndexOf('</body>'));
 });
 return source.replace(/th:src="@\{([^}]+)\}"/g,'src="$1"').replace(/th:href="@\{([^}]+)\}"/g,'href="$1"');
}
async function abrir(t,rol='restaurador',opciones={}){
 const context=await browser.newContext({viewport:opciones.movil?{width:390,height:844}:{width:1280,height:900}});t.after(()=>context.close());
 const page=await context.newPage(),errores=[];page.on('pageerror',e=>errores.push(e.message));t.after(()=>assert.deepEqual(errores,[]));
 const perfil={restauradorId:id,nombreCompleto:'Nombre Privado',correoElectronico:'privado@example.invalid',nombrePublico:'Taller Artesanal',ciudad:'Mérida',
  especialidadRestaurador:'Madera',anosExperienciaRestaurador:0,descripcionBioRestaurador:'Trabajo artesanal',disponibilidadRestaurador:'DISPONIBLE',
  aprobadoPorAdminRestaurador:true,actualizadoEn:'2026-12-17T12:00:00Z',version:0,portafolio:[{fotografiaId:fotoId,url:'https://mjrenew.test/fotos/trabajo.png',orden:0}],...opciones.perfil};
 const state={perfil,guardados:[],aprobaciones:[],errorPerfil:null,errorGuardado:null,retener:false,liberar:null,retenida:null,pendientes:null};
 const responder=(route,status,datos)=>route.fulfill({status,contentType:'application/json',body:JSON.stringify(datos)});
 await page.route('**/*',async route=>{
  const req=route.request(),url=new URL(req.url());
  if(url.hostname!=='mjrenew.test')return route.abort();
  if(['/restaurador','/administrador','/perfil-restaurador'].includes(url.pathname))return route.fulfill({contentType:'text/html',body:html(url.pathname.slice(1))});
  if(url.pathname==='/js/autenticacion.js')return route.fulfill({contentType:'text/javascript',body:`const Auth={getCurrentUser:()=>(${rol==='publico'?'null':JSON.stringify({id,name:'Usuario Prueba',tipo:rol})}),requireAuth(){return this.getCurrentUser()},async actualizarDesdeServidor(){return this.getCurrentUser()},csrfHeaders:async()=>({'X-CSRF-TOKEN':'prueba'})};`});
  if(url.pathname.startsWith('/js/')||url.pathname==='/css/styles.css')return route.fulfill({contentType:url.pathname.endsWith('.css')?'text/css':'text/javascript',
   body:fs.readFileSync(path.join(resources,'static',url.pathname.slice(1)),'utf8').replace(/^@import[^\r\n]*$/gm,'')});
  if(url.pathname.endsWith('/obtenerPerfilRestaurador'))return responder(route,state.errorPerfil||200,state.errorPerfil?{mensaje:'No se pudo cargar el perfil'}:perfil);
  if(url.pathname.endsWith('/actualizarPerfilRestaurador')){
   const contenido=req.postData()||'',multipart=req.headers()['content-type'].startsWith('multipart/');
   const datos=multipart?JSON.parse(contenido.match(/name="datos"[\s\S]*?\r\n\r\n([\s\S]*?)\r\n--/)[1]):req.postDataJSON();
   const nuevas=multipart?(contenido.match(/name="fotos";/g)||[]).length:0;
   state.guardados.push({datos,nuevas,csrf:req.headers()['x-csrf-token']});
   if(state.retener)await new Promise(resolve=>{state.liberar=resolve;state.retenida?.();});
   if(state.errorGuardado)return responder(route,409,{mensaje:state.errorGuardado});
   perfil.portafolio=perfil.portafolio.filter(f=>datos.fotosConservadas.includes(f.fotografiaId));
   for(let i=0;i<nuevas;i++)perfil.portafolio.push({fotografiaId:`nueva-${i}`,url:`https://mjrenew.test/fotos/nueva-${i}.png`,orden:perfil.portafolio.length});
   Object.assign(perfil,datos,{aprobadoPorAdminRestaurador:false,version:perfil.version+1});
   return responder(route,200,perfil);
  }
  if(url.pathname.endsWith('/actualizarDisponibilidadRestaurador')){Object.assign(perfil,req.postDataJSON());perfil.version++;return responder(route,200,perfil);}
  if(url.pathname.includes('/obtenerPerfilPublico/'))return responder(route,perfil.aprobadoPorAdminRestaurador?200:404,perfil.aprobadoPorAdminRestaurador?perfil:{mensaje:'No publicado'});
  if(url.pathname.endsWith('/obtenerRestauradoresPendientesAprobacion')){
   const pendientes=state.pendientes||(!perfil.aprobadoPorAdminRestaurador?[perfil]:[]),numero=Number(url.searchParams.get('page')),size=Number(url.searchParams.get('size'));
   return responder(route,200,{content:pendientes.slice(numero*size,(numero+1)*size),totalElements:pendientes.length,totalPages:Math.ceil(pendientes.length/size)});
  }
  if(url.pathname.includes('/aprobarRestaurador/')){
   const version=req.headers()['if-match'];state.aprobaciones.push({version,csrf:req.headers()['x-csrf-token']});
   if(version!==`"${perfil.version}"`)return responder(route,409,{mensaje:'El perfil cambió. Revisa la versión actual.'});
   perfil.aprobadoPorAdminRestaurador=true;perfil.version++;return responder(route,200,perfil);
  }
  if(url.pathname.endsWith('/obtenerMiDomicilio'))return responder(route,200,{direccionTextoUsuario:'Dirección privada de prueba'});
  if(url.pathname.endsWith('/obtenerMisCobros'))return responder(route,200,[]);
  if(url.pathname.startsWith('/api/'))return responder(route,200,{content:[],totalPages:0,totalElements:0,noLeidas:0});
  return route.fulfill({contentType:'image/svg+xml',body:'<svg xmlns="http://www.w3.org/2000/svg" width="80" height="80"><rect width="80" height="80" fill="#95683c"/></svg>'});
 });
 const ruta=rol==='publico'?'/perfil-restaurador?restauradorId='+id:'/'+rol;
 await page.goto('https://mjrenew.test'+ruta);
 if(rol==='restaurador'){
  await page.getByRole('button',{name:'Mi perfil',exact:true}).click();
  await page.waitForFunction(()=>document.getElementById('perfil-aprobado-badge').textContent!=='—');
 }else if(rol==='administrador'){
  await page.evaluate(()=>showSection('restauradores'));
  await page.waitForFunction(()=>document.getElementById('restauradores-list').getAttribute('aria-busy')==='false');
 }else await page.waitForFunction(()=>document.getElementById('perfil-publico').getAttribute('aria-busy')==='false');
 return{page,state};
}
async function guardar(page){await page.getByRole('button',{name:'Guardar cambios',exact:true}).click();await page.waitForFunction(()=>!document.getElementById('perfil-campos').disabled);}

test('carga nombre ciudad portafolio y cero años sin perder el dato',async t=>{
 const{page}=await abrir(t);assert.equal(await page.locator('#perfil-nombre').inputValue(),'Taller Artesanal');
 assert.equal(await page.locator('#perfil-ciudad').inputValue(),'Mérida');assert.equal(await page.locator('#perfil-experiencia').inputValue(),'0');
 assert.equal(await page.locator('#perfil-portafolio img').count(),1);
});
test('guarda archivos multipart, conserva los propios y muestra revisión pendiente',async t=>{
 const{page,state}=await abrir(t);await page.locator('#perfil-ciudad').fill('Valladolid');
 await page.locator('#perfil-fotos').setInputFiles({name:'trabajo.png',mimeType:'image/png',buffer:Buffer.from('imagen de prueba')});
 await guardar(page);assert.equal(state.guardados.length,1);assert.equal(state.guardados[0].nuevas,1);assert.equal(state.guardados[0].csrf,'prueba');
 assert.deepEqual(state.guardados[0].datos.fotosConservadas,[fotoId]);assert.equal(state.guardados[0].datos.version,0);
 assert.match(await page.locator('#perfil-aprobado-badge').textContent(),/Pendiente/);assert.equal(await page.locator('#perfil-portafolio img').count(),2);
});
test('quita una fotografía mediante sus identificadores sin usar URLs del cliente',async t=>{
 const{page,state}=await abrir(t);await page.getByRole('button',{name:'Quitar del portafolio',exact:true}).click();await guardar(page);
 assert.deepEqual(state.guardados[0].datos.fotosConservadas,[]);assert.equal(state.guardados[0].nuevas,0);assert.equal(await page.locator('#perfil-portafolio img').count(),0);
});
test('rechaza campos obligatorios y archivos excesivos antes de enviar',async t=>{
 const{page,state}=await abrir(t);await page.locator('#perfil-ciudad').fill('');await guardar(page);assert.equal(state.guardados.length,0);
 await page.locator('#perfil-ciudad').fill('Mérida');
 await page.locator('#perfil-fotos').setInputFiles(Array.from({length:12},(_,i)=>({name:`nueva${i}.png`,mimeType:'image/png',buffer:Buffer.from('foto')})));
 await guardar(page);assert.equal(state.guardados.length,0);assert.match(await page.locator('#perfil-error').textContent(),/12 fotografías/);
});
test('bloquea envíos duplicados durante el guardado',async t=>{
 const{page,state}=await abrir(t);state.retener=true;const retenida=new Promise(resolve=>{state.retenida=resolve;});
 await page.evaluate(()=>{guardarPerfilRestaurador();guardarPerfilRestaurador();});await retenida;
 assert.equal(state.guardados.length,1);assert.equal(await page.locator('#perfil-ciudad').isDisabled(),true);
 state.liberar();await page.waitForFunction(()=>!document.getElementById('perfil-campos').disabled);
});
test('un fallo al consultar mantiene bloqueado el guardado hasta recargar',async t=>{
 const{page,state}=await abrir(t);state.errorPerfil=500;
 await page.getByRole('button',{name:'Recargar perfil',exact:true}).click();await page.locator('#perfil-error.visible').waitFor();
 assert.equal(await page.locator('#perfil-ciudad').isDisabled(),true);await page.evaluate(()=>guardarPerfilRestaurador());assert.equal(state.guardados.length,0);
 state.errorPerfil=null;await page.getByRole('button',{name:'Recargar perfil',exact:true}).click();await page.waitForFunction(()=>!document.getElementById('perfil-campos').disabled);
});
test('un conflicto conserva lo escrito y recargar obtiene la versión vigente',async t=>{
 const{page,state}=await abrir(t);state.errorGuardado='El perfil cambió. Recarga.';await page.locator('#perfil-ciudad').fill('Valladolid');await guardar(page);
 assert.equal(await page.locator('#perfil-ciudad').inputValue(),'Valladolid');assert.match(await page.locator('#perfil-error').textContent(),/Recarga/);
 state.errorGuardado=null;state.perfil.ciudad='Cancún';state.perfil.version=2;
 await page.getByRole('button',{name:'Recargar perfil',exact:true}).click();await page.waitForFunction(()=>document.getElementById('perfil-ciudad').value==='Cancún');
 await guardar(page);assert.equal(state.guardados.at(-1).datos.version,2);
});
test('cambiar disponibilidad conserva las ediciones locales sin guardar',async t=>{
 const{page}=await abrir(t);await page.locator('#perfil-bio').fill('Edición local sin guardar');
 await page.locator('#perfil-disponibilidad').selectOption('NO_DISPONIBLE');await page.waitForFunction(()=>!document.getElementById('perfil-campos').disabled);
 assert.equal(await page.locator('#perfil-bio').inputValue(),'Edición local sin guardar');
});
test('la página pública muestra datos y galería como texto seguro',async t=>{
 const{page}=await abrir(t,'publico',{perfil:{descripcionBioRestaurador:'<img src=x onerror="window.__xss=true">'}});
 assert.equal(await page.getByRole('heading',{name:'Taller Artesanal',exact:true}).count(),1);
 assert.match(await page.locator('#perfil-publico').textContent(),/Mérida/);assert.equal(await page.locator('#perfil-publico .modal-gallery img').count(),1);
 assert.equal(await page.evaluate(()=>!!window.__xss),false);assert.equal((await page.locator('#perfil-publico').textContent()).includes('privado@example.invalid'),false);
});
test('un perfil pendiente no muestra información en la página pública',async t=>{
 const{page}=await abrir(t,'publico',{perfil:{aprobadoPorAdminRestaurador:false}});
 assert.match(await page.locator('#perfil-publico').textContent(),/no está publicado/);assert.equal(await page.locator('#perfil-publico img').count(),0);
});
test('administración revisa fotos y aprueba con versión y CSRF',async t=>{
 const{page,state}=await abrir(t,'administrador',{perfil:{aprobadoPorAdminRestaurador:false}});page.on('dialog',d=>d.accept());
 assert.equal(await page.locator('#restauradores-list img').count(),1);
 await page.getByRole('button',{name:'Aprobar perfil',exact:true}).click();await page.waitForFunction(()=>document.getElementById('restauradores-list').textContent.includes('Sin perfiles'));
 assert.deepEqual(state.aprobaciones,[{version:'"0"',csrf:'prueba'}]);
});
test('administración rechaza la revisión antigua y muestra los cambios para volver a revisar',async t=>{
 const{page,state}=await abrir(t,'administrador',{perfil:{aprobadoPorAdminRestaurador:false}});page.on('dialog',d=>d.accept());
 state.perfil.version=1;state.perfil.ciudad='Valladolid';await page.getByRole('button',{name:'Aprobar perfil',exact:true}).click();
 await page.locator('#restauradores-list').getByText(/Valladolid/).waitFor();assert.equal(state.perfil.aprobadoPorAdminRestaurador,false);
 await page.getByRole('button',{name:'Aprobar perfil',exact:true}).click();await page.waitForFunction(()=>document.getElementById('restauradores-list').textContent.includes('Sin perfiles'));
 assert.deepEqual(state.aprobaciones.map(p=>p.version),['"0"','"1"']);
});
test('administración no permite aprobar un perfil incompleto',async t=>{
 const{page}=await abrir(t,'administrador',{perfil:{aprobadoPorAdminRestaurador:false,ciudad:null}});
 assert.equal(await page.getByRole('button',{name:'Aprobar perfil',exact:true}).isDisabled(),true);
});
test('administración recorre todos los perfiles pendientes con total y paginación',async t=>{
 const{page,state}=await abrir(t,'administrador',{perfil:{aprobadoPorAdminRestaurador:false}});
 state.pendientes=Array.from({length:20},(_,i)=>({...state.perfil,restauradorId:`perfil-${i}`,nombrePublico:`Taller ${i}`}));
 await page.evaluate(()=>cargarRestauradoresPendientes());
 assert.equal(await page.locator('#restauradores-list article').count(),8);assert.equal(await page.locator('#stat-restauradores').textContent(),'20');
 for(let i=0;i<2;i++){await page.locator('#revision-siguiente').click();await page.waitForFunction(()=>document.getElementById('restauradores-list').getAttribute('aria-busy')==='false');}
 assert.equal(await page.locator('#restauradores-list article').count(),4);assert.match(await page.locator('#revision-pagina').textContent(),/Página 3 de 3/);
 assert.equal(await page.locator('#revision-siguiente').isDisabled(),true);
});
for(const movil of [false,true])test(`perfil y galería utilizables en ${movil?'móvil':'escritorio'}`,async t=>{
 const{page}=await abrir(t,'restaurador',{movil});
 assert.equal(await page.locator('#perfil-portafolio').evaluate(el=>el.scrollWidth<=el.clientWidth),true);
 assert.equal(await page.locator('#section-perfil').evaluate(el=>el.scrollWidth<=el.clientWidth),true);
 const destino=path.join(root,'build/perfiles-navegador');fs.mkdirSync(destino,{recursive:true});
 await page.screenshot({path:path.join(destino,`editor-${movil?'movil':'escritorio'}.png`),fullPage:true});
});

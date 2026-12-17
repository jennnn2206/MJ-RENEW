const {test,before,after}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(process.env.MJRENEW_PLAYWRIGHT_MODULE||'playwright');
const resources=path.resolve(__dirname,'../../main/resources');let browser;
before(async()=>{browser=await chromium.launch({headless:true,channel:'msedge'});});after(async()=>browser?.close());
const id='10000000-0000-4000-8000-000000000001';
async function abrir(t,movil=false){
 const context=await browser.newContext({viewport:movil?{width:390,height:844}:{width:1280,height:900}});t.after(()=>context.close());
 const page=await context.newPage(),errores=[];page.on('pageerror',e=>errores.push(e.message));t.after(()=>assert.deepEqual(errores,[]));
 let html=fs.readFileSync(path.join(resources,'templates/pages/propietario.html'),'utf8').replace(/th:src="@\{([^}]+)\}"/g,'src="$1"').replace(/th:href="@\{([^}]+)\}"/g,'href="$1"');
 const state={envios:[],status:201,red:false,retener:false,liberar:null,pieza:null};
 const responder=(r,status,d)=>r.fulfill({status,contentType:'application/json',body:JSON.stringify(d)});
 await page.route('**/*',async r=>{
  const req=r.request(),url=new URL(req.url());if(url.hostname!=='mjrenew.test')return r.abort();
  if(url.pathname==='/propietario')return r.fulfill({contentType:'text/html',body:html});
  if(url.pathname==='/js/autenticacion.js')return r.fulfill({contentType:'text/javascript',body:`const Auth={getCurrentUser:()=>({id:'${id}',name:'Prueba',tipo:'propietario'}),requireAuth(){return this.getCurrentUser()},csrfHeaders:async()=>({'X-CSRF-TOKEN':'prueba'})};`});
  if(url.pathname.startsWith('/js/')||url.pathname==='/css/styles.css')return r.fulfill({contentType:url.pathname.endsWith('.css')?'text/css':'text/javascript',body:fs.readFileSync(path.join(resources,'static',url.pathname.slice(1)),'utf8').replace(/^@import[^\r\n]*$/gm,'')});
  if(url.pathname.endsWith('/registrarAntiguedad')){
   const body=req.postData(),datos=JSON.parse(body.match(/name="datos"[\s\S]*?\r\n\r\n([\s\S]*?)\r\n--/)[1]);
   state.envios.push({datos,fotos:(body.match(/name="fotos";/g)||[]).length,csrf:req.headers()['x-csrf-token']});
   if(state.retener)await new Promise(resolve=>state.liberar=resolve);
   if(state.red)return r.abort('failed');
   if(state.status!==201)return responder(r,state.status,{mensaje:'<img src=x onerror=alert(1)> Corrige la dirección'});
   state.pieza={antiguedadId:id,tipoMueble:'MESA',estadoActualAntiguedad:'PIEZA_CAPTURADA'};return responder(r,201,state.pieza);
  }
  if(url.pathname.endsWith('/obtenerMisAntiguedades'))return responder(r,200,{content:state.pieza?[state.pieza]:[]});
  if(url.pathname.includes('/obtenerDetalleAntiguedad/'))return responder(r,200,{...state.pieza,materialMueble:'OTRO',materialOtro:'<b>Bambú</b>',estiloMueble:'OTRO',estiloOtro:'Regional',fotosEstadoInicial:[],ubicacion:{direccionValidada:'<img src=x onerror=alert(1)> Calle de prueba',latitud:20.97,longitud:-89.62,geocodificadaEn:'2026-12-17T12:00:00Z',fuente:'© OpenStreetMap contributors (ODbL). Nominatim local'}});
  if(url.pathname.endsWith('/obtenerMisCobros'))return responder(r,200,[]);
  if(url.pathname.startsWith('/api/'))return responder(r,200,{content:[],noLeidas:0});
  return r.fulfill({contentType:'image/svg+xml',body:'<svg xmlns="http://www.w3.org/2000/svg" width="20" height="20"/>'});
 });
 await page.goto('https://mjrenew.test/propietario');await page.evaluate(()=>openNuevaPiezaModal());return{page,state};
}
async function llenar(page){
 await page.locator('#np-tipo').selectOption('MESA');await page.locator('#np-direccion').fill('Calle 60, Centro, Mérida, Yucatán');
 for(const [i,campo]of['frente','lado','posterior'].entries())await page.locator('#np-'+campo).setInputFiles({name:campo+'.png',mimeType:'image/png',buffer:Buffer.from('imagen-'+i)});
}
async function guardar(page){await page.locator('#np-submit').click();await page.waitForFunction(()=>!document.getElementById('np-submit').disabled);}
test('envía dirección dimensiones y ángulos ordenados con UUID y CSRF',async t=>{
 const{page,state}=await abrir(t);await llenar(page);await page.locator('#np-alto').fill('80.25');
 await page.locator('#np-material').selectOption('OTRO');await page.locator('#np-material-otro').fill('Bambú');
 await guardar(page);assert.equal(state.envios.length,1);const e=state.envios[0];assert.equal(e.fotos,3);assert.equal(e.csrf,'prueba');assert.equal(e.datos.materialOtro,'Bambú');assert.equal(e.datos.altoCmAntiguedad,'80.25');assert.match(e.datos.solicitudCapturaId,/^[\da-f-]{36}$/);assert.equal(await page.locator('#modal-nueva-pieza').evaluate(e=>e.classList.contains('open')),false);
});
test('muestra y exige otro material y estilo sin enviar textos ocultos antiguos',async t=>{
 const{page,state}=await abrir(t);await llenar(page);await page.locator('#np-estilo').selectOption('OTRO');await guardar(page);assert.equal(state.envios.length,0);assert.match(await page.locator('#np-error').textContent(),/estilo/);
 await page.locator('#np-estilo-otro').fill('Regional');await page.locator('#np-estilo').selectOption('COLONIAL');await guardar(page);assert.equal(state.envios[0].datos.estiloOtro,null);
});
for(const caso of ['tipo','direccion','frente','lado','posterior','webp','grande','extras','total','negativo','decimales','maximo'])test('valida antes de enviar: '+caso,async t=>{
 const{page,state}=await abrir(t);await llenar(page);
 if(caso==='tipo')await page.locator('#np-tipo').selectOption('');
 if(caso==='direccion')await page.locator('#np-direccion').fill(' ');
 if(['frente','lado','posterior'].includes(caso))await page.locator('#np-'+caso).setInputFiles([]);
 if(caso==='webp')await page.locator('#np-frente').setInputFiles({name:'foto.webp',mimeType:'image/webp',buffer:Buffer.from('webp')});
 if(caso==='grande')await page.locator('#np-frente').setInputFiles({name:'foto.png',mimeType:'image/png',buffer:Buffer.alloc(10*1024*1024+1)});
 if(caso==='extras')await page.locator('#np-extras').setInputFiles(Array.from({length:8},(_,i)=>({name:i+'.png',mimeType:'image/png',buffer:Buffer.from('imagen'+i)})));
 if(caso==='total'){
  const f=i=>({name:i+'.png',mimeType:'image/png',buffer:Buffer.alloc(10*1024*1024,i)});
  for(const[c,i]of[['frente',1],['lado',2],['posterior',3]])await page.locator('#np-'+c).setInputFiles(f(i));await page.locator('#np-extras').setInputFiles([f(4),f(5)]);
 }
 if(caso==='negativo')await page.locator('#np-alto').fill('-1');if(caso==='decimales')await page.locator('#np-alto').fill('1.001');if(caso==='maximo')await page.locator('#np-peso').fill('10000');
 await guardar(page);assert.equal(state.envios.length,0);assert.ok(await page.locator('#np-error').textContent());
});
test('bloquea doble envío y cierre mientras espera al servidor',async t=>{
 const{page,state}=await abrir(t);await llenar(page);state.retener=true;await page.locator('#np-submit').click();await page.waitForFunction(()=>document.getElementById('np-submit').disabled);
 await page.evaluate(()=>{registrarNuevaPieza();Modal.closeAll();});assert.equal(await page.locator('#modal-nueva-pieza').evaluate(e=>e.classList.contains('open')),true);
 while(!state.liberar)await new Promise(r=>setTimeout(r,10));state.liberar();await page.waitForFunction(()=>!document.getElementById('np-submit').disabled);assert.equal(state.envios.length,1);
});
for(const modo of ['red','500'])test('reintenta resultado incierto con el mismo contenido y UUID: '+modo,async t=>{
 const{page,state}=await abrir(t);await llenar(page);state.red=modo==='red';state.status=modo==='500'?500:201;await guardar(page);
 assert.equal(await page.locator('#np-direccion').isDisabled(),true);await page.evaluate(()=>{Modal.closeAll();openNuevaPiezaModal();});
 state.red=false;state.status=201;await guardar(page);assert.equal(state.envios.length,2);assert.deepEqual(state.envios[0],state.envios[1]);
});
for(const status of [400,409,503])test('permite corregir tras HTTP '+status+' y muestra mensaje como texto',async t=>{
 const{page,state}=await abrir(t);await llenar(page);state.status=status;await guardar(page);assert.equal(await page.locator('#np-direccion').isDisabled(),false);
 assert.equal(await page.locator('#np-error img').count(),0);assert.match(await page.locator('#np-error').textContent(),/Corrige/);
 state.status=201;await page.locator('#np-direccion').fill('Calle precisa 123, Mérida');await guardar(page);assert.equal(state.envios[0].datos.solicitudCapturaId,state.envios[1].datos.solicitudCapturaId);
});
test('un registro confirmado abre la siguiente intención con UUID nuevo y campos vacíos',async t=>{
 const{page,state}=await abrir(t);await llenar(page);await guardar(page);await page.evaluate(()=>openNuevaPiezaModal());assert.equal(await page.locator('#np-direccion').inputValue(),'');await llenar(page);await guardar(page);assert.notEqual(state.envios[0].datos.solicitudCapturaId,state.envios[1].datos.solicitudCapturaId);
});
test('ficha privada muestra dirección y otros como texto sin ejecutar HTML',async t=>{
 const{page}=await abrir(t);await llenar(page);await guardar(page);await page.evaluate(id=>abrirDetallePieza(id),id);await page.waitForSelector('.captura-ubicacion');assert.match(await page.locator('.captura-ubicacion').textContent(),/Coordenadas: 20.97, -89.62/);assert.equal(await page.locator('.captura-ubicacion img').count(),0);assert.match(await page.locator('#detalle-pieza-content').textContent(),/<b>Bambú<\/b>/);
});
test('formulario usable en móvil con vista previa de los tres ángulos',async t=>{
 const{page}=await abrir(t,true);await llenar(page);assert.equal(await page.locator('#np-previews img').count(),3);assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);await guardar(page);
});
test('dirección pendiente queda explícita sin mostrar coordenadas ni atribuir una validación',async t=>{
 const{page}=await abrir(t);await page.evaluate(()=>{const c=document.getElementById('detalle-pieza-content');c.replaceChildren();CapturaAntiguedad.mostrarUbicacion(c,{direccionIngresada:'<img src=x onerror=alert(1)> Calle registrada',estadoValidacion:'PENDIENTE'});});
 assert.match(await page.locator('.captura-ubicacion').textContent(),/Pendiente de validar/);assert.equal(await page.locator('.captura-ubicacion img').count(),0);assert.doesNotMatch(await page.locator('.captura-ubicacion').textContent(),/Coordenadas:/);
});
test('ficha histórica informa que aún no tiene una ubicación registrada',async t=>{
 const{page}=await abrir(t);await page.evaluate(()=>{const c=document.getElementById('detalle-pieza-content');c.replaceChildren();CapturaAntiguedad.mostrarUbicacion(c,null);});
 assert.match(await page.locator('.captura-ubicacion').textContent(),/sin una ubicación/);
});

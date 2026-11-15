// Descriptor provisional de datos: no resuelve referencias ni ejecuta proveedores.
const core = ['authenticationRef','baseUrlRef','usersRef','sloRef','telemetryRef','datasetRef','restorationRef'];
const allowed = new Set([...core,'samplesRef']);
function clone(value) {
  return JSON.parse(JSON.stringify(value,(_,v)=>{
    if ((typeof v==='number'&&!Number.isFinite(v))||['undefined','function','symbol','bigint'].includes(typeof v)) {
      throw new TypeError('El contrato solo admite datos JSON finitos');
    }
    return v;
  }));
}
export function prepareIntegration(plan,{references={},execByOperation={},thresholds=null}={}) {
  if (!plan?.provisional || !plan.scenarios || !Object.keys(plan.scenarios).length) {
    throw new TypeError('Plan provisional de escenarios ausente');
  }
  const refs={};
  for(const [key,value] of Object.entries(references)) {
    if(!allowed.has(key)||typeof value!=='string'||!/^[A-Za-z0-9._/#@-]{1,160}$/.test(value)) {
      throw new TypeError('Referencia simbólica no válida: '+key);
    }
    refs[key]=value;
  }
  for(const [operation,hook] of Object.entries(execByOperation)) {
    if(!['create','map'].includes(operation)||typeof hook!=='string'||!/^[A-Za-z_$][A-Za-z0-9_$]*$/.test(hook)) {
      throw new TypeError('Hook no válido');
    }
  }
  const scenarios=clone(plan.scenarios), operations=new Set(), missing=[];
  for(const scenario of Object.values(scenarios)) {
    const operation=scenario.tags?.operation;
    if(!['create','map'].includes(operation)) throw new TypeError('Operación no válida');
    operations.add(operation);
    if(Object.hasOwn(execByOperation,operation)) scenario.exec=execByOperation[operation];
    else if(!missing.includes('exec:'+operation)) missing.push('exec:'+operation);
  }
  const required=[...core,...(operations.has('create')?['samplesRef']:[])];
  for(const key of required) if(!refs[key]) missing.push(key);
  const options={scenarios};
  if(thresholds===null) missing.push('thresholds');
  else {
    if(typeof thresholds!=='object'||Array.isArray(thresholds)||!Object.keys(thresholds).length) {
      throw new TypeError('Thresholds deben proceder del kit');
    }
    options.thresholds=clone(thresholds);
  }
  return {provisional:true,options,references:refs,missingBindings:missing,bindingsComplete:missing.length===0,
    executionEvidence:false,windows:clone(plan.windows??[]),adapterParameters:clone(plan.adapterParameters??{})};
}

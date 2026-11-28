// Configuraciones provisionales: sin imports de k6, red, autenticación ni exportadores.
const hooks = {create:'createIncident', map:'readMap'};

function integer(value, name, minimum = 1) {
  if (!Number.isSafeInteger(value) || value < minimum) throw new TypeError(name + ' no válido');
  return value;
}
function budget(config) {
  const preAllocatedVUs = integer(config.preAllocatedVUs,'preAllocatedVUs');
  const maxVUs = integer(config.maxVUs,'maxVUs');
  if (maxVUs < preAllocatedVUs) throw new TypeError('maxVUs < preAllocatedVUs');
  return {preAllocatedVUs,maxVUs};
}
function duration(seconds) { return integer(seconds,'durationSeconds') + 's'; }
function window(label, startSeconds, seconds, target) {
  return {label,startSeconds,endSeconds:startSeconds+seconds,target};
}
function stagesForCapacity(config, startTarget) {
  if (!Array.isArray(config.stages) || config.stages.length === 0) throw new TypeError('stages ausentes');
  let previous = startTarget, elapsed = 0, hasRamp = false;
  const windows = [], stages = [];
  config.stages.forEach((stage,index) => {
    const seconds = integer(stage.durationSeconds,'durationSeconds');
    const target = integer(stage.target,'target');
    if (stage.kind === 'hold') {
      if (target !== previous) throw new TypeError('Una meseta conserva el target anterior');
    } else if (stage.kind === 'ramp') {
      const next = config.stages[index+1];
      if (target <= previous || next?.kind !== 'hold' || next.target !== target) {
        throw new TypeError('Cada rampa creciente requiere su meseta');
      }
      hasRamp = true;
    } else throw new TypeError('kind no válido');
    windows.push(window('level-' + index + '-' + stage.kind,elapsed,seconds,target));
    stages.push({duration:duration(seconds),target});
    elapsed += seconds;
    previous = target;
  });
  if (!hasRamp) throw new TypeError('El perfil creciente requiere una rampa');
  return {stages,windows};
}
function capacity(config, gracefulStop) {
  if (!Object.hasOwn(hooks,config.operation)) throw new TypeError('operation no válida');
  const common = {exec:hooks[config.operation],startTime:'0s',gracefulStop,
    tags:{experiment:'exp2',operation:config.operation}};
  let scenario, windows, adapterParameters = {};
  if (config.model === 'ramping-vus') {
    const startVUs = integer(config.startVUs,'startVUs');
    if (!Number.isFinite(config.pacingSeconds) || config.pacingSeconds < 0) {
      throw new TypeError('pacingSeconds explícito obligatorio');
    }
    const built = stagesForCapacity(config,startVUs);
    scenario = {...common,executor:config.model,startVUs,stages:built.stages};
    windows = built.windows;
    adapterParameters = {pacingSeconds:config.pacingSeconds};
  } else if (config.model === 'constant-arrival-rate') {
    const rate = integer(config.rate,'rate'), seconds = integer(config.durationSeconds,'durationSeconds');
    scenario = {...common,executor:config.model,rate,timeUnit:'1s',duration:duration(seconds),...budget(config)};
    windows = [window('steady',0,seconds,rate)];
  } else if (config.model === 'ramping-arrival-rate') {
    const startRate = integer(config.startRate,'startRate');
    const built = stagesForCapacity(config,startRate);
    scenario = {...common,executor:config.model,startRate,timeUnit:'1s',stages:built.stages,...budget(config)};
    windows = built.windows;
  } else throw new TypeError('model no válido');
  return {provisional:true,scenarios:{capacity:scenario},windows,adapterParameters};
}
function spike(config, gracefulStop) {
  if (!['mixed','create-control'].includes(config.variant)) throw new TypeError('variant no válida');
  const phaseKeys = ['baselineSeconds','rampUpSeconds','spikeSeconds','rampDownSeconds','recoverySeconds'];
  const labels = ['baseline','ramp-up','spike','ramp-down','recovery'];
  const seconds = phaseKeys.map(key => integer(config.phases?.[key],key));
  let elapsed = 0;
  const windows = seconds.map((value,i) => {
    const result = window(labels[i],elapsed,value,null); elapsed += value; return result;
  });
  const scenarios = {};
  for (const [name,operation] of [['creates','create'],['map','map']]) {
    const input = config[operation];
    const base = integer(input?.baseRate,'baseRate'), peak = integer(input?.spikeRate,'spikeRate');
    if (peak <= base) throw new TypeError('spikeRate debe superar baseRate');
    const target = operation === 'map' && config.variant === 'create-control' ? base : peak;
    const targets = [base,target,target,base,base];
    scenarios[name] = {executor:'ramping-arrival-rate',exec:hooks[operation],startTime:'0s',
      startRate:base,timeUnit:'1s',stages:seconds.map((value,i) => ({duration:duration(value),target:targets[i]})),
      ...budget(input),gracefulStop,tags:{experiment:'exp3',operation}};
  }
  return {provisional:true,scenarios,windows,adapterParameters:{}};
}

export function buildScenarioPlan(config) {
  if (!config || typeof config !== 'object') throw new TypeError('Configuración ausente');
  const gracefulStop = integer(config.gracefulStopSeconds,'gracefulStopSeconds',0) + 's';
  if (config.experiment === 2) return capacity(config,gracefulStop);
  if (config.experiment === 3) return spike(config,gracefulStop);
  throw new TypeError('Experimento no válido');
}

export function phaseAt(windows, elapsedSeconds) {
  if (!Number.isFinite(elapsedSeconds) || elapsedSeconds < 0) throw new TypeError('Tiempo no válido');
  return windows.find(w => elapsedSeconds >= w.startSeconds && elapsedSeconds < w.endSeconds)?.label ?? null;
}

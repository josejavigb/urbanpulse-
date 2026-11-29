import { readFileSync } from 'node:fs';
import { buildScenarioPlan } from './scenarios.mjs';

// Solo previsualización: no hay modo de ejecución ni cliente HTTP.
try {
  const args = process.argv.slice(2);
  if (args.length !== 4 || args[0] !== '--config' || args[2] !== '--profile') {
    throw new Error('Uso: node preview.mjs --config archivo.json --profile nombre');
  }
  const examples = JSON.parse(readFileSync(args[1],'utf8'));
  if (!examples.profiles || !Object.hasOwn(examples.profiles,args[3])) throw new Error('Perfil inexistente');
  process.stdout.write(JSON.stringify(buildScenarioPlan(examples.profiles[args[3]]),null,2) + '\n');
} catch (error) {
  process.stderr.write(error.message + '\n');
  process.exitCode = 2;
}

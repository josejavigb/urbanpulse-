import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

// Comprobar la configuración efectiva sin imprimir las credenciales interpoladas.
const root = fileURLToPath(new URL('../../', import.meta.url));
const env = { ...process.env, COMPOSE_DISABLE_ENV_FILE: '1', EXTERNAL_DATA_SERVICE_KEY: 'test-only-config-key' };
delete env.URBANPULSE_CONTEXT_MODE;
delete env.URBANPULSE_DELIVERY_EXTERNAL_DATA_URL;
const result = spawnSync('docker', ['compose', '--profile', 'app', '--profile', 'observability',
  'config', '--format', 'json'], { cwd: root, encoding: 'utf8', env });
assert.equal(result.status, 0, 'Docker Compose debe poder interpretar la configuración');
const config = JSON.parse(result.stdout);

test('014 conecta el modo remoto y el mismo destino sin compartir la clave AEMET', () => {
  assert.equal(config.services.backend.environment.URBANPULSE_CONTEXT_MODE, 'remote');
  assert.equal(config.services.backend.environment.URBANPULSE_DELIVERY_EXTERNAL_DATA_URL,
    'http://external-data-service:8080/internal/v1/context-resolutions');
  assert.ok(config.services.backend.environment.EXTERNAL_DATA_SERVICE_KEY ===
    config.services['external-data-service'].environment.EXTERNAL_DATA_SERVICE_KEY,
    'La clave interna debe coincidir; no se imprimen sus valores');
  assert.ok(!Object.hasOwn(config.services.backend.environment, 'AEMET_API_KEY'));
});

test('la validación desplegada usa nombres y volumen aislados, sin puertos al host', () => {
  const validation = spawnSync('docker', ['compose', '-p', 'urbanpulse-p5-validation', '--profile', 'app',
    '-f', 'docker-compose.yml', '-f', 'services/external-data/compose.validation.yml',
    'config', '--format', 'json'], { cwd: root, encoding: 'utf8', env });
  assert.equal(validation.status, 0, 'El Compose de validación debe ser válido');
  const isolated = JSON.parse(validation.stdout);
  assert.equal(isolated.services['external-data-db'].container_name, 'urbanpulse-p5-validation-db');
  assert.equal(isolated.services['external-data-service'].container_name, 'urbanpulse-p5-validation-service');
  assert.equal(isolated.volumes.urbanpulse_external_data_pgdata.name, 'urbanpulse-p5-validation_urbanpulse_external_data_pgdata');
  for (const name of ['external-data-db', 'external-data-service']) {
    assert.ok(!isolated.services[name].ports?.length);
  }
});

test('el servicio solo depende de su base y no publica puertos', () => {
  const service = config.services['external-data-service'];
  assert.ok(service);
  assert.deepEqual(Object.keys(service.depends_on), ['external-data-db']);
  assert.equal(service.depends_on['external-data-db'].condition, 'service_healthy');
  assert.equal(service.ports?.length ?? 0, 0);
  assert.equal(service.environment.EXTERNAL_DATA_DB_URL, 'jdbc:postgresql://external-data-db:5432/external_data');
  assert.ok(Object.keys(service.environment).every(key => !key.startsWith('AUDIT_') && !key.startsWith('JWT_')));
});

test('la validación integrada conserva aislados los datos y puertos de Exp2', () => {
  const validation = spawnSync('docker', ['compose', '-p', 'urbanpulse-p5-final',
    '--profile', 'app', '--profile', 'observability', '-f', 'docker-compose.yml',
    '-f', 'services/external-data/compose.integrated-validation.yml',
    'config', '--format', 'json'], { cwd: root, encoding: 'utf8', env: {
      ...env, BACKEND_ATTACHMENTS_VOLUME: 'urbanpulse_exp2_v020_photos',
      BACKEND_DB_NAME: 'urbanpulse_bench', DB_NAME: 'urbanpulse_bench',
    } });
  assert.equal(validation.status, 0, 'El Compose integrado debe ser válido');
  const isolated = JSON.parse(validation.stdout);
  assert.ok(!isolated.services.k6);
  for (const service of Object.values(isolated.services)) {
    assert.ok(service.container_name.startsWith('urbanpulse-p5-final-'));
    for (const port of service.ports ?? []) {
      assert.equal(port.host_ip, '127.0.0.1');
      assert.ok(Number(port.published) >= 13000);
    }
    for (const volume of service.volumes ?? []) {
      if (volume.type === 'volume') {
        assert.ok(!volume.source.includes('exp2'));
        assert.ok(isolated.volumes[volume.source].name.startsWith('urbanpulse-p5-final_'));
        assert.ok(!isolated.volumes[volume.source].external);
      }
    }
  }
  assert.equal(isolated.services.backend.environment.DB_URL,
    'jdbc:postgresql://postgres:5432/urbanpulse');
  assert.equal(isolated.services.postgres.environment.POSTGRES_DB, 'urbanpulse');
  assert.equal(isolated.services['postgres-exporter'].environment.DATA_SOURCE_URI,
    'postgres:5432/urbanpulse?sslmode=disable');
  assert.equal(isolated.services.backend.environment.URBANPULSE_CONTEXT_MODE, 'remote');
  assert.equal(isolated.services.backend.environment.SPRING_APPLICATION_JSON, '');
  for (const name of ['postgres', 'audit-db', 'external-data-db', 'external-data-service']) {
    assert.ok(!isolated.services[name].ports?.length);
  }
});

test('PostgreSQL tiene base y volumen exclusivos sin puerto al host', () => {
  const database = config.services['external-data-db'];
  assert.ok(database);
  assert.equal(database.image, 'postgres:16');
  assert.equal(database.environment.POSTGRES_DB, 'external_data');
  assert.equal(database.ports?.length ?? 0, 0);
  const ownVolume = database.volumes.find(volume => volume.target === '/var/lib/postgresql/data').source;
  assert.equal(ownVolume, 'urbanpulse_external_data_pgdata');
  for (const other of ['postgres', 'audit-db']) {
    assert.ok(config.services[other].volumes.every(volume => volume.source !== ownVolume));
  }
});

test('el perfil normal no inicia datos externos ni su base', () => {
  const normal = spawnSync('docker', ['compose', 'config', '--services'], { cwd: root, encoding: 'utf8', env });
  assert.equal(normal.status, 0);
  assert.ok(!normal.stdout.split(/\r?\n/).some(name => name.startsWith('external-data-')));
});

test('regression: el wrapper conserva LF incluso con autocrlf de Windows', () => {
  const attributes = spawnSync('git', ['-c', 'core.autocrlf=true', 'check-attr', 'eol', '--',
    'services/external-data/mvnw'], { cwd: root, encoding: 'utf8' });
  assert.equal(attributes.status, 0);
  assert.ok(attributes.stdout.trim().endsWith(': eol: lf'));
  assert.ok(!readFileSync(new URL('./mvnw', import.meta.url)).includes(13));
});

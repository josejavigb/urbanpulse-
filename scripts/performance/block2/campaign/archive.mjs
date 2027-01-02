import { createHash } from 'node:crypto';
import { readdirSync, lstatSync, openSync, readSync, closeSync, existsSync, mkdirSync, copyFileSync, readFileSync, writeFileSync } from 'node:fs';
import { join, relative, dirname, isAbsolute, sep } from 'node:path';
import { fail } from './policy.mjs';
export function hashFile(file) {
  const hash = createHash('sha256'), fd = openSync(file, 'r'), buffer = Buffer.alloc(1024 * 1024);
  try { let n; while ((n = readSync(fd, buffer, 0, buffer.length, null))) hash.update(buffer.subarray(0, n)); }
  finally { closeSync(fd); }
  return hash.digest('hex');
}
export function files(dir) {
  return readdirSync(dir).sort().flatMap(name => {
    const file = join(dir, name), stat = lstatSync(file);
    if (stat.isSymbolicLink()) fail('ARCHIVE_SYMLINK');
    return stat.isDirectory() ? files(file) : [file];
  });
}
export function scanText(text) {
  if (/eyJ[\w-]{5,}\.[\w-]{5,}\.[\w-]{5,}|(?:JWT_SECRET|AEMET_API_KEY|EXTERNAL_DATA_SERVICE_KEY)\s*[=:]|-----BEGIN .*PRIVATE KEY-----|[?&](?:api_key|token|signature)=/i.test(text)) fail('PRIVATE_EVIDENCE');
}
export function scanFile(file) {
  const fd = openSync(file, 'r'), buffer = Buffer.alloc(65536); let previous = '';
  try { let n; while ((n = readSync(fd, buffer, 0, buffer.length, null))) {
    const text = previous + buffer.subarray(0,n).toString('utf8'); scanText(text); previous = text.slice(-1024);
  } } finally { closeSync(fd); }
}
export function archive(source, destination) {
  if (existsSync(destination)) fail('ARCHIVE_EXISTS');
  const entries = files(source).map(file => ({ file, path: relative(source,file).split(sep).join('/') }));
  for (const e of entries) {
    if (!/\.(json|json\.gz|csv|txt|log|md)$/.test(e.path) || /(^|\/)\.|\.env|SHA256SUMS/.test(e.path)) fail('ARCHIVE_FILE');
    if (!e.path.endsWith('.gz')) scanFile(e.file);
  }
  mkdirSync(destination);
  const hashes = [];
  for (const e of entries) {
    const target = join(destination,e.path); mkdirSync(dirname(target),{recursive:true}); copyFileSync(e.file,target);
    const hash = hashFile(e.file); if (hashFile(target)!==hash) fail('ARCHIVE_COPY'); hashes.push(`${hash}  ${e.path}`);
  }
  writeFileSync(join(destination,'SHA256SUMS'), hashes.join('\n')+'\n', {flag:'wx'});
  verifyArchive(destination);
}
export function verifyArchive(dir) {
  const manifest = join(dir,'SHA256SUMS'); if (!existsSync(manifest)) fail('ARCHIVE_INCOMPLETE');
  const listed = new Set();
  for (const line of readFileSync(manifest,'utf8').trim().split('\n')) {
    const m=/^([a-f0-9]{64})  (.+)$/.exec(line); if (!m) fail('ARCHIVE_MANIFEST');
    const path=m[2];
    if (isAbsolute(path)||path.includes('\\')||path.split('/').includes('..')||listed.has(path)) fail('ARCHIVE_PATH');
    listed.add(path);
    if (!existsSync(join(dir,path))||hashFile(join(dir,path))!==m[1]) fail('ARCHIVE_HASH');
  }
  const actual=files(dir).map(f=>relative(dir,f).split(sep).join('/')).filter(f=>f!=='SHA256SUMS');
  if(actual.length!==listed.size||actual.some(f=>!listed.has(f))) fail('ARCHIVE_CONTENTS');
  return hashFile(manifest);
}

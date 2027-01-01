import { readdirSync, readFileSync, copyFileSync, mkdirSync, existsSync } from 'node:fs';
import paths, { join, relative, dirname } from 'node:path';
import { hash, atomic, scan, fail } from './core.mjs';
export async function compress(runtime,directory,pathApi=paths){
 // GNU tar interpreta E:/... como host remoto. Solo Node recibe el cwd nativo;
 // tar recibe nombres relativos, también con Git Bash y sin depender de cygpath.
 const name=pathApi.basename(directory);
 return runtime.command('tar',['-czf',name+'.tar.gz','-C',name,'.'],{cwd:pathApi.dirname(directory),timeout:180000,recovery:true});
}
export function tree(dir){return readdirSync(dir,{withFileTypes:true}).flatMap(e=>{
 if(e.isSymbolicLink())fail('ARCHIVE_SYMLINK');const p=join(dir,e.name);if(e.isDirectory())return tree(p);if(!e.isFile())fail('ARCHIVE_TYPE');return [p];
}).sort();}
export function seal(source,target){
 if(existsSync(target))fail('ARCHIVE_EXISTS');
 const records=tree(source).map(file=>{if(!/\.(json|txt|md|csv)$/.test(file)||file.includes('.env'))fail('ARCHIVE_FILE');scan(readFileSync(file,'utf8'));return {file,name:relative(source,file),sha:hash(file)};});
 mkdirSync(target,{recursive:true});
 for(const r of records){const dest=join(target,r.name);mkdirSync(dirname(dest),{recursive:true});copyFileSync(r.file,dest);if(hash(dest)!==r.sha||hash(r.file)!==r.sha)fail('ARCHIVE_HASH');}
 atomic(join(target,'manifest.json'),{schema:1,files:records.map(({name,sha})=>({name,sha}))});return records.length;
}

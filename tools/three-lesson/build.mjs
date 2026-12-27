// From the repository root:
// npm install --prefix build/depth-lab --ignore-scripts --no-save three@0.188.0 esbuild@0.28.2
// node tools/three-lesson/build.mjs
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { Script } from 'node:vm';
import assert from 'node:assert/strict';
import { inspectLessonHtml } from '../course-source/lib.mjs';

const here=path.dirname(fileURLToPath(import.meta.url));
const modules=path.resolve(here,'../../build/depth-lab/node_modules');
const require=createRequire(path.resolve(modules,'../package.json'));
const esbuild=require('esbuild');
const read=file=>fs.readFileSync(file,'utf8').replaceAll('\r\n','\n');
const three=path.resolve(modules,'three');
assert.equal(JSON.parse(read(path.join(three,'package.json'))).version,'0.188.0');
assert.equal(esbuild.version,'0.28.2');
const license=read(path.join(three,'LICENSE'));
const result=await esbuild.build({
  entryPoints:[path.join(here,'garden.js')],nodePaths:[modules],bundle:true,
  minify:true,supported:{'template-literal':false},format:'iife',globalName:'Garden',target:'es2020',write:false,
  banner:{js:'/* Three.js r188\n'+license+'*/'}
});
// Reuse the exact lesson, including the two embedded images, motion clock,
// navigation and the original renderer for devices without WebGL 2.
let html=read(path.resolve(here,'../../app/src/main/assets/lessons/butterfly.html'));
function edit(key,replacement) {
  assert.equal(html.split(key).length,2,'Expected one template hook: '+key);
  html=html.replace(key,()=>replacement);
}
edit('</title>',' · Three.js</title>');
edit('</style>',`
#world { position:absolute; inset:0; width:100%; height:100%; pointer-events:none }
#stage[data-engine="flat"] #world { opacity:0 }
#stage[data-engine="three"] :is(.art,#insect) { visibility:hidden }
#stage[data-engine="three"] header small::after { content:"  /  3D" }
#stage[data-engine="flat"] header small::after { content:"  /  2D" }
</style>`);
edit('<script>', '<script>\n'+result.outputFiles[0].text+'\n</script>\n<script>\nconst wings={};');
edit('return function flap(', 'Object.assign(wings,{rear,front});\n  return function flap(');
edit('const flap=butterfly(bug), text=lettering();',`const flap=butterfly(bug);
    const world=Garden.create(stage,wings);
    const text=world?.type || lettering();`);
edit('      move(valley,x+10*d,y,zoom);', '      if(!world?.live) {\n        move(valley,x+10*d,y,zoom);');
edit('      const rest=landed=', '      }\n      const rest=landed=');
edit('      move(bug,px,py,span,',`      if(world?.live) {
        world.draw({pose, px:px-(22+33*rest)*d, py, span, d, rest, wingPhase, time, depth, elapsed});
      } else {
        move(bug,px,py,span,`);
edit('      if(elapsed<=1.65', '      }\n      if(elapsed<=1.65');
edit('    document.addEventListener(\'visibilitychange\',sync);',`    stage.addEventListener('flat-render',sync);
    document.addEventListener('visibilitychange',sync);`);
for(const [,script] of html.matchAll(/<script>([\s\S]*?)<\/script>/g)) new Script(script);
assert.deepEqual(await inspectLessonHtml(html,'butterfly-three'),[]);
fs.writeFileSync(path.resolve(here,'../examples/butterfly-three.html'), html);
console.log('butterfly-three.html',Buffer.byteLength(html),'bytes');

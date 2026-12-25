// Build a private 16:9 edition from the original standalone Foxy storybook.
// Usage: node tools/foxy-tv.mjs source.html artwork-directory new.html
import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';
import { Script } from 'node:vm';

const [source, folder, output] = process.argv.slice(2);
assert(output, 'Usage: node tools/foxy-tv.mjs source.html artwork-directory new.html');
assert.notEqual(path.resolve(source).toLowerCase(), path.resolve(output).toLowerCase());
const local = name => fs.readFileSync(new URL(name, import.meta.url), 'utf8');
const scenes = JSON.parse(local('foxy-layout.json'));
let html = fs.readFileSync(source, 'utf8').replaceAll('\r\n','\n');
assert(!html.includes('data-frame="16x9"'), 'Use the original 2:1 edition as input');
assert(html.includes('function pictureVisit(page)') && html.includes('function sceneMotion(ctx, name, t)'));
const record = key => {
  const marker = 'const ' + key + ' = ';
  const at = html.indexOf(marker);
  assert(at >= 0, 'Missing ' + key);
  const line = html.slice(at + marker.length, html.indexOf(';\n', at));
  return JSON.parse(line);
};
const content = record('LESSON_CONTENT');
const media = record('LESSON_MEDIA');
const put = (key, value) => {
  const at = html.indexOf('const ' + key + ' = ') + key.length + 9;
  html = html.slice(0, at) + JSON.stringify(value).replaceAll('<','\\u003c') + html.slice(html.indexOf(';\n', at));
};
const dimensions = b => {
  assert(b.toString('ascii',0,4)==='RIFF' && b.toString('ascii',8,12)==='WEBP','Expected WebP');
  switch(b.toString('ascii',12,16)) {
    case 'VP8 ': return [b.readUInt16LE(26)&16383, b.readUInt16LE(28)&16383];
    case 'VP8X': return [1+b.readUIntLE(24,3),1+b.readUIntLE(27,3)];
    case 'VP8L': return [1+(b.readUInt16LE(21)&16383),1+((b.readUInt32LE(21)>>>14)&16383)];
    default: throw new Error('Unknown WebP');
  }
};
const offsets={};
for(const key of Object.keys(media.images).filter(k=>k.startsWith('scene-'))){
  const name=key.slice(6), file=path.join(folder,name+'.webp');
  const bytes=fs.readFileSync(file), [w,h]=dimensions(bytes);
  assert(w*9===h*16 && w>=1280, file+' must be native 16:9, got '+w+'x'+h);
  media.images[key]='data:image/webp;base64,'+bytes.toString('base64');
  const offset=scenes[name].dy;
  assert(Number.isFinite(offset) && offset>=0 && offset<=75);
  offsets[name]=offset;
  console.log(name,w,h);
}
assert.equal(Object.keys(offsets).length,9);
for(const place of content.places){
  const {star:[x,y], hits}=scenes[place.id];
  assert(x>=5 && x<=95 && y>=5 && y<=85 && hits.length);
  for(const [l,t,w,h] of hits) assert(l>=0 && t>=0 && w>0 && h>0 && l+w<=100 && t+h<=100);
  Object.assign(place.spot,{x,y,hits});
}
put('LESSON_CONTENT',content);
put('LESSON_MEDIA',media);
function patch(before,after) {
  assert(html.includes(before), 'Missing template fragment: '+before);
  html=html.replace(before,()=>after);
}
patch('<section id="stage"', '<section id="stage" data-frame="16x9"');
patch('</head>', '<style>\n'+local('foxy-tv.css')+'</style>\n</head>');
patch(' · 童话版</title>',' · 童话版 16∶9</title>');
// Normalize legacy templates without affecting already corrected input.
html=html
  .replace(".spot { position: absolute; transform: translate(-50%,-50%);", ".spot { position: absolute; translate: -50% -50%;")
  .replace(".spot.found { animation: landing .35s backwards;", ".spot.found { animation: none;")
  .replace("@keyframes speak { to { scale: 1.15; } }", "@keyframes speak { to { filter: brightness(1.16); } }")
  .replace("button:active:not(:disabled) { scale: .965; }", "button:active:not(:disabled) { filter: brightness(.94); }")
  .replace("button.animate([{scale:'1'},{scale:'1.045'},{scale:'1'}]", "button.animate([{filter:'brightness(1)'},{filter:'brightness(1.1)'},{filter:'brightness(1)'}]");
// Preserve circular effects at any resolution. The original weather paths
// are authored on a 1200x600 plane inside the new 1200x675 composition.
patch('function sceneMotion(ctx, name, t) {\n  ctx.save();',
  'const artOffsets='+JSON.stringify(offsets)+';\nfunction sceneMotion(ctx, name, t) {\n  ctx.save();\n  ctx.translate(0,artOffsets[name] || 0);');
patch('1200 × 600 coordinate system','1200 × 675 coordinate system');
patch('1200x600 stage.', '1200x600 plane with per-scene offsets.');
html=html.replaceAll('.height / 600, 0, 0)', '.height / 675, 0, 0)')
         .replaceAll('1200,600);','1200,675);').replaceAll('1200, 600);','1200, 675);');
patch('* 600 / rect.height : 300;', '* 675 / rect.height : 337.5;');
assert.equal(html.split('.height / 675, 0, 0)').length,3);
for (const match of html.matchAll(/<script\b[^>]*>([\s\S]*?)<\/script>/gi)) new Script(match[1]);
fs.writeFileSync(output,html);

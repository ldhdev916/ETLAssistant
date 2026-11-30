const test=require('node:test'),assert=require('node:assert/strict');
const {ICON_IDS,ICON_THEMES,appIconId,recolorBitmap}=require('../electron/icon-colors.cjs');
const {validCommand}=require('../electron/validation.cjs');
const px=(rgb,a=255)=>[Math.round(rgb[2]*a/255),Math.round(rgb[1]*a/255),Math.round(rgb[0]*a/255),a];

test('app icon ids match Android and iOS choices',()=>{
  assert.deepEqual(ICON_IDS,['default','sky','forest','sunset']);
  for(const id of ICON_IDS)assert.equal(appIconId(id),id);
  for(const bad of ['', 'neon', null, {}, 'Default'])assert.equal(appIconId(bad),null);
});
test('recolor keeps shape, alpha and anti-aliased edges',()=>{
  const from=ICON_THEMES.default,to=ICON_THEMES.sunset;
  const mid=[0,1,2].map(k=>Math.round((from.body[k]+from.face[k])/2));
  const input=Buffer.from([...px(from.body),...px(from.face),...px(from.eyes),...px(from.body,128),0,0,0,0,...px(mid)]);
  const out=recolorBitmap(input,from,to),at=i=>[out[i*4+2],out[i*4+1],out[i*4]];
  assert.deepEqual(at(0),to.body);assert.deepEqual(at(1),to.face);assert.deepEqual(at(2),to.eyes);
  assert.equal(out[3*4+3],128);assert.ok(Math.abs(Math.round(out[3*4+2]*255/128)-to.body[0])<=2);
  assert.deepEqual([...out.subarray(16,20)],[0,0,0,0]);
  at(5).forEach((v,k)=>assert.ok(Math.abs(v-(to.body[k]+to.face[k])/2)<=2));
  assert.deepEqual(recolorBitmap(input,from,from),input);
});
test('meal commands are allowed with bounded shapes',()=>{
  assert(validCommand({action:'mealSettings',settings:{decision:'ON',restaurants:['b302']}}));
  assert(!validCommand({action:'mealSettings',settings:['x']}));assert(!validCommand({action:'mealSettings'}));
  assert(validCommand({action:'mealRefresh'}));assert(validCommand({action:'mealRefresh',force:true}));assert(!validCommand({action:'mealRefresh',force:'yes'}));
});

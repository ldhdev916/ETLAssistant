// 앱 아이콘 색 고르기(Windows). Android·iOS와 같은 4종(default/sky/forest/sunset)이며 마스코트 모양은 그대로 두고
// 몸·얼굴·눈 색만 바꾼다. 데스크톱 아이콘은 배경이 투명해 배경색은 쓰지 않는다.
// 트레이·창·알림 아이콘에 쓰며, 실행 파일(시작 메뉴·바탕화면 바로가기) 아이콘은 바꾸지 않는다.
const ICON_IDS=['default','sky','forest','sunset'];
const hex=value=>[1,3,5].map(i=>parseInt(value.slice(i,i+2),16));
const ICON_THEMES={
  default:{body:hex('#659CD2'),face:hex('#F8F7F3'),eyes:hex('#182C4A')},
  sky:{body:hex('#3A74C9'),face:hex('#FFFFFF'),eyes:hex('#13284D')},
  forest:{body:hex('#7CCFAE'),face:hex('#FFF4DF'),eyes:hex('#12352E')},
  sunset:{body:hex('#EC7656'),face:hex('#FFF8F0'),eyes:hex('#4A2318')},
};
function appIconId(value){return ICON_IDS.includes(value)?value:null;}

// 원래 색 세 개 중 두 색의 섞임(경계의 안티에일리어싱)으로 보고 같은 비율로 새 색을 섞는다.
function remap(rgb,from,to){
  const keys=['body','face','eyes'];let best=null;
  for(let i=0;i<keys.length;i++)for(let j=i;j<keys.length;j++){
    const a=from[keys[i]],b=from[keys[j]],d=[0,1,2].map(k=>a[k]-b[k]),len=d[0]*d[0]+d[1]*d[1]+d[2]*d[2];
    const t=len?Math.max(0,Math.min(1,((rgb[0]-b[0])*d[0]+(rgb[1]-b[1])*d[1]+(rgb[2]-b[2])*d[2])/len)):1;
    const mix=[0,1,2].map(k=>b[k]+d[k]*t),err=(rgb[0]-mix[0])**2+(rgb[1]-mix[1])**2+(rgb[2]-mix[2])**2;
    if(!best||err<best.err)best={err,i,j,t};
  }
  const a=to[keys[best.i]],b=to[keys[best.j]];
  return [0,1,2].map(k=>Math.round(b[k]+(a[k]-b[k])*best.t));
}

// Electron NativeImage.toBitmap()의 BGRA(알파 미리 곱함) 픽셀을 바꾼 새 버퍼. 투명 픽셀은 그대로 둔다.
function recolorBitmap(bitmap,from,to){
  const out=Buffer.from(bitmap);
  for(let p=0;p+3<out.length;p+=4){
    const alpha=out[p+3];if(!alpha)continue;
    const rgb=[out[p+2],out[p+1],out[p]].map(v=>Math.min(255,v*255/alpha));
    const next=remap(rgb,from,to);
    out[p]=Math.round(next[2]*alpha/255);out[p+1]=Math.round(next[1]*alpha/255);out[p+2]=Math.round(next[0]*alpha/255);
  }
  return out;
}
module.exports={ICON_IDS,ICON_THEMES,appIconId,recolorBitmap};

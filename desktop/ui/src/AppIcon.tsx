import {useEffect,useState} from 'react';
import type {AppIconId,ShellState} from './types';

/** 앱 아이콘 색(Android·iOS와 같은 4종). 트레이·창·알림 아이콘과 앱 안 마스코트에 쓰고, 실행 파일·바로가기 아이콘은 그대로다. */
export const appIcons:{id:AppIconId;label:string;body:string;face:string;eyes:string}[]=[
  {id:'default',label:'기본',body:'#659CD2',face:'#F8F7F3',eyes:'#182C4A'},
  {id:'sky',label:'하늘',body:'#3A74C9',face:'#FFFFFF',eyes:'#13284D'},
  {id:'forest',label:'숲',body:'#7CCFAE',face:'#FFF4DF',eyes:'#12352E'},
  {id:'sunset',label:'노을',body:'#EC7656',face:'#FFF8F0',eyes:'#4A2318'},
];
export function useAppIconTheme(id:AppIconId|undefined){useEffect(()=>{document.documentElement.dataset.appIcon=id||'default';},[id]);}
const BODY='M54,14 C72,14 84,28 84,49 L84,53 C89,57 94,63 96,68 C98,73 95,77 91,77 C87,77 85,75 82,73 C81,81 77,86 73,89 L73,90 C73,94 70,96 66,96 L64,96 C60,96 58,94 58,90 L58,88 L50,88 L50,90 C50,94 48,96 44,96 L42,96 C38,96 35,94 35,90 L35,89 C31,86 27,81 26,73 C23,75 21,77 17,77 C13,77 10,73 12,68 C14,63 19,57 24,53 L24,49 C24,28 36,14 54,14 Z';
function Swatch({icon}:{icon:typeof appIcons[number]}) {
  return <svg viewBox="0 0 108 108" width="44" height="44" aria-hidden="true"><path fill={icon.body} d={BODY}/><rect x="31" y="32" width="46" height="26" rx="13" fill={icon.face}/><g fill={icon.eyes}><circle cx="44" cy="45" r="3.5"/><circle cx="64" cy="45" r="3.5"/></g></svg>;
}
export function AppIconPicker({shell}:{shell:ShellState}) {
  const current=shell.appIcon||'default';const [error,setError]=useState('');
  async function choose(id:AppIconId){setError('');try{await window.youngmini.control('appIcon',id);}catch{setError('아이콘을 저장하지 못했어요. 다시 시도해 주세요.');}}
  return <section><h3>앱 아이콘</h3><div className="app-icon-choices" role="radiogroup" aria-label="앱 아이콘">{appIcons.map(icon=><button key={icon.id} type="button" role="radio" aria-checked={current===icon.id} aria-label={`${icon.label} 아이콘`} className={current===icon.id?'selected':''} onClick={()=>void choose(icon.id)}><Swatch icon={icon}/><span>{icon.label}</span></button>)}</div><p className="muted">트레이, 창, 알림과 앱 안 아이콘이 바뀌어요. 시작 메뉴·바탕화면 바로가기 아이콘은 그대로예요.</p>{error&&<p role="alert">{error}</p>}</section>;
}

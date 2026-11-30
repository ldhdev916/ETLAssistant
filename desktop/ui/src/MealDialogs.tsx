import {useEffect,useState} from 'react';
import {Button,TextButton,Checkbox,Loading} from '@montage-ui/core';
import type {State,MealState,MealKey,MealEntry,MealItem} from './types';
import {command} from './types';
import {Dialog} from './Dialogs';

/** 학식 메뉴 알림(Windows). 사양은 Android와 같다: 식당 고르기(위치 권한 없음), 끼니별 켜기·시각, 주말, 메뉴 보기. */
export const mealKeys:MealKey[]=['breakfast','lunch','dinner'];
export const mealLabels:Record<MealKey,string>={breakfast:'아침',lunch:'점심',dinner:'저녁'};
export const MEAL_PICK_DESC='고른 식당의 학식 메뉴를 끼니 시각에 알려 드려요. 위치 권한은 쓰지 않아요.';
const hhmm=(n:number)=>`${String(Math.floor(n/60)).padStart(2,'0')}:${String(n%60).padStart(2,'0')}`;
const minutes=(s:string)=>Number(s.slice(0,2))*60+Number(s.slice(3));
const price=(n:number)=>`${n.toLocaleString('ko-KR')}원`;
function save(settings:Record<string,unknown>){command({action:'mealSettings',settings});}
export function toggleRestaurant(list:string[],id:string){return list.includes(id)?list.filter(x=>x!==id):[...list,id];}

export function RestaurantPicker({meal,selected,onChange}:{meal:MealState;selected:string[];onChange:(ids:string[])=>void}) {
  if(!meal.groups.length)return <p className="muted">식당 목록을 불러오고 있어요.</p>;
  return <div className="meal-picker">{meal.groups.map(g=><fieldset key={g.area}><legend>{g.area}</legend><div className="meal-picker-grid">{g.restaurants.map(r=><label className="check-label" key={r.id}><Checkbox aria-label={r.name} checked={selected.includes(r.id)} onCheckedChange={()=>onChange(toggleRestaurant(selected,r.id))}/>{r.name}</label>)}</div></fieldset>)}</div>;
}

function MealTimes({meal,enabled,onToggle,withTimes}:{meal:MealState;enabled:Record<MealKey,boolean>;onToggle:(key:MealKey,on:boolean)=>void;withTimes:boolean}) {
  return <div className="meal-times">{mealKeys.map(k=><div className="meal-time" key={k}><label className="check-label"><Checkbox aria-label={`${mealLabels[k]} 알림`} checked={enabled[k]} onCheckedChange={v=>onToggle(k,v)}/>{mealLabels[k]}{!withTimes&&<span className="muted">{hhmm(meal.settings.minutes[k])}</span>}</label>{withTimes&&<input type="time" aria-label={`${mealLabels[k]} 알림 시각`} value={hhmm(meal.settings.minutes[k])} disabled={!enabled[k]} onChange={e=>{if(e.target.value)save({minutes:{[k]:minutes(e.target.value)}});}}/>}</div>)}</div>;
}

/** 설정 → 학식 알림. 바꾸는 즉시 저장한다. */
export function MealPreferences({state}:{state:State}) {
  const meal=state.meal,s=meal.settings,on=s.decision==='ON';
  return <section className="meal-preferences"><h3>학식 알림</h3><p className="muted">{MEAL_PICK_DESC} 메뉴가 없는 날(휴무·방학)은 알리지 않아요. 앱이 트레이에서 실행 중일 때 알려요.</p>
    <label className="check-label"><Checkbox aria-label="학식 메뉴 알림 받기" checked={on} onCheckedChange={v=>save({decision:v?'ON':'DECLINED'})}/>학식 메뉴 알림 받기</label>
    {on&&<>
      <strong className="meal-subhead">자주 가는 식당</strong>
      <RestaurantPicker meal={meal} selected={s.restaurants} onChange={restaurants=>save({restaurants})}/>
      <strong className="meal-subhead">알림 받을 끼니</strong>
      <MealTimes meal={meal} enabled={s.enabled} withTimes onToggle={(k,v)=>save({enabled:{[k]:v}})}/>
      <label className="check-label"><Checkbox aria-label="주말에도 받기" checked={s.weekends} onCheckedChange={weekends=>save({weekends})}/>주말에도 받기</label>
      <p className="muted" role="status">{meal.summary}</p>
    </>}
  </section>;
}

/** 첫 실행 안내의 학식 단계: 고른 내용은 "완료"에서 저장하고, "건너뛰기"면 끈 것으로 저장한다(설정에서 나중에 켤 수 있음). */
export function MealOnboardingStep({state,selected,enabled,onSelect,onToggle}:{state:State;selected:string[];enabled:Record<MealKey,boolean>;onSelect:(ids:string[])=>void;onToggle:(key:MealKey,on:boolean)=>void}) {
  return <section className="meal-preferences"><h3>자주 가는 식당을 골라 볼까요?</h3><p className="muted">{MEAL_PICK_DESC}</p>
    <RestaurantPicker meal={state.meal} selected={selected} onChange={onSelect}/>
    <strong className="meal-subhead">알림 받을 끼니</strong><p className="muted">메뉴가 없는 날(휴무·방학)은 알리지 않아요. 시각은 설정 → 학식 알림에서 바꿀 수 있어요.</p>
    <MealTimes meal={state.meal} enabled={enabled} withTimes={false} onToggle={onToggle}/>
  </section>;
}
export function finishMealOnboarding(selected:string[],enabled:Record<MealKey,boolean>,skip:boolean) {
  save(skip||!selected.length?{decision:'DECLINED'}:{decision:'ON',restaurants:selected,enabled});
}

/** 기존 사용자에게 한 번 묻는 창(고르지도 거절하지도 않았고 "나중에" 기간이 지났을 때). 닫기는 "나중에"와 같다. */
export function MealPrompt({state,onClose}:{state:State;onClose:()=>void}) {
  const [selected,setSelected]=useState<string[]>(state.meal.settings.restaurants);
  function later(){save({later:true});onClose();}
  return <Dialog open title="학식 메뉴도 알려 드릴까요?" onClose={later} footer={<><TextButton color="assistive" onClick={()=>{save({decision:'DECLINED'});onClose();}}>안 받을래요</TextButton><TextButton color="assistive" onClick={later}>나중에</TextButton><Button disabled={!selected.length} onClick={()=>{save({decision:'ON',restaurants:selected});onClose();}}>알림 받기</Button></>}>
    <section className="meal-preferences"><p>자주 가는 식당을 고르면 점심·저녁 시간에 그 식당 메뉴를 알려 드려요. 위치 권한은 쓰지 않아요.</p>
      <RestaurantPicker meal={state.meal} selected={selected} onChange={setSelected}/>
      <p className="muted">설정 → 학식 알림에서 끼니와 시각을 언제든 바꿀 수 있어요.</p></section>
  </Dialog>;
}

function defaultMeal():MealKey{const h=Number(new Intl.DateTimeFormat('en-GB',{timeZone:'Asia/Seoul',hour:'numeric',hour12:false}).format(new Date()));return h<10?'breakfast':h<15?'lunch':'dinner';}
function itemText(i:MealItem){return i.name+(i.no_meat?' (고기 없음)':'');}
function EntryView({entry}:{entry:MealEntry}) {
  return <><ul className="meal-items">{entry.items.map((i,n)=><li key={n}><span>{itemText(i)}</span>{i.price!=null&&<small>{price(i.price)}</small>}</li>)}</ul>{(entry.hours||entry.busy)&&<small className="meal-hours">{[entry.hours&&`운영 ${entry.hours}`,entry.busy&&`혼잡 ${entry.busy}`].filter(Boolean).join(' · ')}</small>}{entry.notes.map((n,i)=><small className="meal-hours" key={i}>{n}</small>)}</>;
}

/** 메뉴 보기: 오늘·내일, 끼니별. 자주 가는 식당이 먼저 온다. 열 때 필요하면 받는다. */
export function MealView({state,onClose,onSettings}:{state:State;onClose:()=>void;onSettings:()=>void}) {
  const meal=state.meal,[day,setDay]=useState(0),[key,setKey]=useState<MealKey>(defaultMeal);
  useEffect(()=>{command({action:'mealRefresh'});},[]);
  const current=meal.days[day],favorites=meal.settings.restaurants;
  const rows=(current?.menu?.restaurants||[]).filter(r=>r.meals[key]?.items.length).sort((a,b)=>{const ia=favorites.indexOf(a.id),ib=favorites.indexOf(b.id);return (ia<0?999:ia)-(ib<0?999:ib);});
  return <Dialog open wide title="학식 메뉴" onClose={onClose} footer={<><TextButton color="assistive" onClick={onSettings}>알림 설정</TextButton><Button onClick={onClose}>완료</Button></>}>
    <div className="meal-toolbar"><div className="agenda-tabs meal-tabs" role="tablist" aria-label="날짜">{meal.days.map((d,i)=><button key={d.date} role="tab" aria-selected={i===day} className={i===day?'active':''} onClick={()=>setDay(i)}>{d.label}</button>)}</div><div className="agenda-tabs meal-tabs" role="tablist" aria-label="끼니">{mealKeys.map(k=><button key={k} role="tab" aria-selected={k===key} className={k===key?'active':''} onClick={()=>setKey(k)}>{mealLabels[k]}</button>)}</div><TextButton size="small" disabled={meal.fetching} onClick={()=>command({action:'mealRefresh',force:true})}>{meal.fetching?<><Loading size={14}/> 받는 중…</>:'새로고침'}</TextButton></div>
    {!favorites.length&&<p className="muted">자주 가는 식당을 고르면 그 식당이 위에 보이고 끼니 시각에 알려 드려요. <TextButton size="small" onClick={onSettings}>식당 고르기</TextButton></p>}
    {meal.error&&<p className="school-errors" role="alert">{meal.error}</p>}
    {!current?.menu?<p className="empty-small">{meal.fetching?'메뉴를 받고 있어요.':'아직 받은 메뉴가 없어요. 새로고침을 눌러 주세요.'}</p>:!rows.length?<p className="empty-small">{mealLabels[key]} 메뉴가 아직 올라오지 않았거나 운영하지 않아요.</p>:
      <div className="meal-list">{rows.map(r=><article className="meal-card" key={r.id}><h4>{r.name}{favorites.includes(r.id)&&<span className="meal-favorite">자주 가는 곳</span>}</h4><EntryView entry={r.meals[key]!}/></article>)}</div>}
    <p className="muted meal-source">출처: {meal.source||'서울대학교 생활협동조합 식단'}{current?.menu?` · ${new Date(current.menu.fetchedAt).toLocaleString('ko-KR',{timeZone:'Asia/Seoul',month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'})} 받음`:''}</p>
  </Dialog>;
}

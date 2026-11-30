package kr.snu.etlassistant.meal

/** 생협 식단 페이지(2026-11-30) 줄인 것: 날짜 입력 + menu-table(긴 칸은 앞부분만). */
object MealTestFixture {
    const val DATE = "2026-11-30"

    val HTML: String = """
<input type="date" name="date" class="datetime" value="2026-11-30">
<table class="menu-table">
  <thead>
  <tr>
  <td class="title">
  <a href="https://snuco.snu.ac.kr/foodmenu/?mod&orderby=ASC">
  식당  </a>
  </td>
  <td class="breakfast">아침</td>
  <td class="lunch">점심</td>
  <td class="dinner">저녁</td>
  </tr>
  </thead>
  <tbody>
  <tr>
  <td class="title">
  학생회관식당 (880-5543)  </td>
  <td class="breakfast">무쇠고기국백반 : 3,000원<br />
<br />
※ 운영시간 : 08:00~10:00</td>
  <td class="lunch">핫커리치킨텐더 : 6,000원<br />
콩나물밥&amp;양념장(#) : 3,000원<br />
병천식순대국밥 : 6,000원<br />
<br />
※ 운영시간 : 11:00~14:30<br />
※ 혼잡시간 : 11:50~12:20<br />
<br />
&nbsp;</td>
  <td class="dinner">제육김치두루치기&amp;온두부 : 6,000원<br />
해물동그랑땡채소볶음(#) : 3,000원<br />
<br />
※ 운영시간 : 17:00~19:00</td>
  </tr>
  <tr>
  <td class="title">
  자하연식당 3층 (880-7889)  </td>
  <td class="breakfast"></td>
  <td class="lunch">뚝배기추어탕(#) : 13,000원<br />
차돌버터솥밥&amp;명란무침 : 14,000원<br />
&lt;+세미뷔페&gt;<br />
메추리알장조림<br />
느타리버섯볶음<br />
그린샐러드<br />
열무된장국<br />
후식<br />
&lt;뷔페 특성상 메뉴의 조기품절<br />
가능성이 있으니 양해 부탁드립니다&gt;<br />
<br />
※ 운영시간 : 11:30~14:00<br />
※ 혼잡시간 : 11:30~12:30</td>
  <td class="dinner">※ 저녁 단체예약문의: 02-880-7889</td>
  </tr>
  <tr>
  <td class="title">
  자하연식당 2층 (880-7888)  </td>
  <td class="breakfast"></td>
  <td class="lunch">사골떡만두국 : 6,000원<br />
알참치덮밥(#) : 6,000원<br />
<br />
※ 운영시간 : 11:30~14:00<br />
※ 혼잡시간 : 11:50~12:30</td>
  <td class="dinner">옛날통닭 : 6,000원<br />
<br />
※ 운영시간 : 17:00~18:30<br />
※ 혼잡시간 : 17:50~18:20</td>
  </tr>
  <tr>
  <td class="title">
  예술계식당 (876-1006)  </td>
  <td class="breakfast"></td>
  <td class="lunch">&lt;A코너&gt;뚝배기)날치알밥, 핫도그, 그린샐러드 : 6,500원<br />
<br />
※ 운영시간 : 11:30 ~ 14:00<br />
<br />
&lt;B코너&gt;오므라이스, 돈가스*소스, 국물떡볶이 : 6,000원<br />
<br />
※ 운영시간 : 11:30 ~ 13:00<br />
<br />
&lt;C코너&gt;셀프라면, 밥, 김치 : 3,000원</td>
  <td class="dinner">떡만두국, 참나물전, 두부양념조림 : 6,000원<br />
<br />
※ 운영시간 : 17:00 ~ 18:30</td>
  </tr>
  <tr>
  <td class="title">
  두레미담 (880-9358)  </td>
  <td class="breakfast"></td>
  <td class="lunch">&lt;셀프코너&gt; 7,000원<br />
잡곡밥<br />
샤브우육버섯전골<br />
순살닭볶음탕<br />
꼬치없는소떡갈떡구이<br />
베이컨야끼우동<br />
마늘쫑지무침<br />
깍두기<br />...<br />
※운영시간 : 11:00~14:00</td>
  <td class="dinner">&lt;셀프코너&gt; 7,000원<br />
베이컨계란볶음밥<br />
두부팽이미소국<br />
사천짜장돈육찜<br />
시즈닝깐풍볼<br />
짜사이무침<br />
버터와플과자<br />
포기김치<br />...<br />
※운영시간 : 17:00~19:00</td>
  </tr>
  <tr>
  <td class="title">
  동원관식당 (880-8697)  </td>
  <td class="breakfast"></td>
  <td class="lunch">낙지연포탕 : 6,000원<br />
치즈돈까스&amp;미니우동 : 6,500원<br />
<br />
※ 운영시간 : 11:00~14:00<br />
※ 혼잡시간 : 11:30~12:10</td>
  <td class="dinner"></td>
  </tr>
  <tr>
  <td class="title">
  기숙사식당 (881-9072)  </td>
  <td class="breakfast"></td>
  <td class="lunch">목살김치찌개 : 6,000원<br />
<br />
※ 운영시간 : 11:30~13:30<br />
<br />
&nbsp;<br />
<br />
&nbsp;</td>
  <td class="dinner">새우필라프&amp;닭강정 : 6,000원<br />
<br />
※ 운영시간 : 17:30~19:00<br />
<br />
&nbsp;<br />
<br />
&nbsp;</td>
  </tr>
  <tr>
  <td class="title">
  3식당 (880-5545)  </td>
  <td class="breakfast"></td>
  <td class="lunch">사골떡국&amp;제육김치볶음 : 6,000원<br />
규동&amp;타코야끼 : 6,000원<br />
<br />
&lt;든든한끼샐러드코너&gt;<br />
갈릭슈림프샐러드(채식변경가능) : 9,500원<br />
※ 든든한끼샐러드 코너는 항상 채식변경가능합니다<br />
<br />
※ 운영시간 : 11:00~14:00<br />
※ 혼잡시간 : 11:50~12:20</td>
  <td class="dinner"></td>
  </tr>
  <tr>
  <td class="title">
  302동식당 (880-1939)  </td>
  <td class="breakfast"></td>
  <td class="lunch">&lt;뷔페&gt; 6,500원<br />
<br />
목살김치찌개<br />
생선까스<br />
단호박범벅<br />
명엽채아몬드볶음<br />
상추겉절이<br />
그린샐러드&amp;오늘의차<br />
<br />
※운영시간: 11:30~13:30<br />
※혼잡시간: 11:50~12:20</td>
  <td class="dinner">&lt;뷔페&gt; 6,500원<br />
<br />
핫커리&amp;치킨까스<br />
샐러드냉파스타<br />
꼬치없는소떡소떡<br />
오복채무침<br />
유부미소국<br />
그린샐러드&amp;오늘의차<br />
<br />
※운영시간: 17:00~18:30</td>
  </tr>
  <tr>
  <td class="title">
  301동식당 (889-8955)  </td>
  <td class="breakfast">&lt;천원의아침밥&gt;<br />
참치김치컵밥&amp;두유 : 1,000원<br />
김밥&amp;두유: 1,000원<br />
즉석떡국OR즉석라면: 1,000원<br />
※  Take- Out전용<br />
※  학생증 지참<br />
※ 08:20~준비수량 소진시까지<br />
※ 카페안쪽 피키피커스에서 수령</td>
  <td class="lunch">&lt;식사&gt;<br />
얼큰닭가슴살쌀국수 : 6,500원<br />
(뚝)뚝배기불고기: 6,500원<br />
※ 운영시간 11:30~13:30<br />
<br />
&lt;TAKE-OUT&gt;<br />
닭가슴살큐브샐러드 : 5,500원<br />
헬스팩 : 6,000원<br />...<br />
※ 운영시간 11:30~13:30</td>
  <td class="dinner"></td>
  </tr>
  <tr>
  <td class="title">
  * 버거운버거 (878-9288)  </td>
  <td class="breakfast">&lt;버거운\'s 실속세트 메뉴&gt;<br />
<br />
한입떡복이 세트 - 눈꽃치즈떡볶이 + 순살후라이드치킨 반마리 + 음료 1잔 = 16,700원<br />
<br />
한입떡말이 세트 - 눈꽃치즈떡볶이 + 김말이 10조각 = 6,900원<br />
<br />
한입베이크 세트 - 달콤비프치즈베이크 + 케이준순살강정(소) + 음료 1잔 = 12,000원<br />
<br />...<br />
※ 운영시간 : 학기중 평일, 주말 09 ~ 20시 / 라스트오더 19시:40분</td>
  <td class="lunch">&lt;버거운\'s 실속세트 메뉴&gt;<br />
<br />
한입떡복이 세트 - 눈꽃치즈떡볶이 + 순살후라이드치킨 반마리 + 음료 1잔 = 16,700원<br />
<br />
한입떡말이 세트 - 눈꽃치즈떡볶이 + 김말이 10조각 = 6,900원<br />
<br />
한입베이크 세트 - 달콤비프치즈베이크 + 케이준순살강정(소) + 음료 1잔 = 12,000원<br />
<br />...<br />
※ 운영시간 : 학기중 평일, 주말 09 ~ 20시 / 라스트오더 19시:40분</td>
  <td class="dinner">&lt;버거운\'s 실속세트 메뉴&gt;<br />
<br />
한입떡복이 세트 - 눈꽃치즈떡볶이 + 순살후라이드치킨 반마리 + 음료 1잔 = 16,700원<br />
<br />
한입떡말이 세트 - 눈꽃치즈떡볶이 + 김말이 10조각 = 6,900원<br />
<br />
한입베이크 세트 - 달콤비프치즈베이크 + 케이준순살강정(소) + 음료 1잔 = 12,000원<br />
<br />...<br />
※ 운영시간 : 학기중 평일, 주말 09 ~ 20시 / 라스트오더 19시:40분</td>
  </tr>
  <tr>
  <td class="title">
  * 공대간이식당 (889-8956)  </td>
  <td class="breakfast"></td>
  <td class="lunch">&lt; 메 뉴 &gt;<br />
<br />
짜장면 : 4,500 원<br />
짬뽕 : 4,500 원<br />
고기소보로 볶음밥 : 4,500 원<br />
곱빼기메뉴 : 5,000 원<br />
콤비메뉴 : 5,900 원<br />
순두부짬뽕 : 6,300원<br />...<br />
※ 운영시간 : 11 : 00 ~ 18 : 30</td>
  <td class="dinner">&lt; 메 뉴 &gt;<br />
<br />
짜장면 : 4,500 원<br />
짬뽕 : 4,500 원<br />
고기소보로 볶음밥 : 4,500 원<br />
곱빼기메뉴 : 5,000 원<br />
콤비메뉴 : 5,900 원<br />
순두부짬뽕 : 6,300원<br />...<br />
※ 운영시간 : 11 : 00 ~ 18 : 30</td>
  </tr>
  <tr>
  <td class="title">
  * 220동식당 (887-1123)  </td>
  <td class="breakfast">&lt;경성 돈카츠&gt;<br />
유부우동 : 5,500원<br />
매운돈카츠 : 7,900원<br />
새우튀김카레우동 : 6,900원<br />
등심까츠 : 6,900원<br />
왕돈까스 : 8,900원<br />
새우튀김옛날 등심돈까스 : 8,200원<br />
치즈돈까스 : 7,900원<br />...</td>
  <td class="lunch">&lt;경성 돈카츠&gt;<br />
유부우동 : 5,500원<br />
매운돈카츠 : 7,900원<br />
새우튀김카레우동 : 6,900원<br />
등심까츠 : 6,900원<br />
왕돈까스 : 8,900원<br />
새우튀김옛날 등심돈까스 : 8,200원<br />
치즈돈까스 : 7,900원<br />...</td>
  <td class="dinner">&lt;경성 돈카츠&gt;<br />
유부우동 : 5,500원<br />
매운돈카츠 : 7,900원<br />
새우튀김카레우동 : 6,900원<br />
등심까츠 : 6,900원<br />
왕돈까스 : 8,900원<br />
새우튀김옛날 등심돈까스 : 8,200원<br />
치즈돈까스 : 7,900원<br />...</td>
  </tr>
  </tbody>
  </table>
""".trimIndent()
}

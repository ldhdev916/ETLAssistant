import Foundation
import Testing
import ETLKit
import NotifyKit
@testable import AssistantKit

// 학식 메뉴 도구(snu_menu)와 생협 식단 페이지 클라이언트(2026-11-30).

private let mealHtml = #"""
<table class="menu-table"><thead><tr><td class="title">식당</td><td class="lunch">점심</td></tr></thead><tbody>
<tr><td class="title">학생회관식당 (880-5543)</td>
<td class="breakfast">무쇠고기국백반 : 3,000원<br />※ 운영시간 : 08:00~10:00</td>
<td class="lunch">핫커리치킨텐더 : 6,000원<br />콩나물밥&amp;양념장(#) : 3,000원<br /><br />※ 운영시간 : 11:00~14:30<br />※ 혼잡시간 : 11:50~12:20</td>
<td class="dinner">제육김치두루치기 : 6,000원</td></tr>
<tr><td class="title">302동식당 (880-1939)</td>
<td class="breakfast"></td>
<td class="lunch">&lt;뷔페&gt; 6,500원<br />목살김치찌개<br />※운영시간: 11:30~13:30</td>
<td class="dinner"></td></tr>
</tbody></table>
"""#

/// 생협 식단 페이지 가짜 응답(호스트별이 아니라 이 클래스 전용 처리기).
private final class MealStub: URLProtocol, @unchecked Sendable {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var handler: (@Sendable (URLRequest) -> (Int, [String: String], String))?
    static func set(_ h: @escaping @Sendable (URLRequest) -> (Int, [String: String], String)) { lock.withLock { handler = h } }
    static func session() -> URLSession {
        let c = URLSessionConfiguration.ephemeral
        c.protocolClasses = [MealStub.self]
        return URLSession(configuration: c)
    }
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        guard let h = MealStub.lock.withLock({ MealStub.handler }) else {
            client?.urlProtocol(self, didFailWithError: URLError(.notConnectedToInternet))
            return
        }
        let (code, headers, body) = h(request)
        var all = headers
        all["Content-Type"] = all["Content-Type"] ?? "text/html; charset=UTF-8"
        let resp = HTTPURLResponse(url: request.url!, statusCode: code, httpVersion: "HTTP/1.1", headerFields: all)!
        client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
    override func stopLoading() {}
}

/// 처리기가 받은 요청(다른 스레드에서 불린다).
private final class SeenRequests: @unchecked Sendable {
    private let lock = NSLock()
    private var list: [URLRequest] = []
    func add(_ r: URLRequest) { lock.withLock { list.append(r) } }
    var all: [URLRequest] { lock.withLock { list } }
}

private let mealNow = EtlLogic.parseInstant("2026-11-30T09:00:00+09:00")!

private func mealToolbox(favorites: [String] = ["302동식당"], store: MealMenuStore = MealMenuStore(InMemoryStore()),
                         client: MealClient = MealClient(session: MealStub.session(), resolve: { _ in [[147, 46, 0, 1]] })) -> Toolbox {
    Toolbox(tokens: { "tok-SECRET-123" },
            myDeadlines: MyDeadlineStore(InMemoryStore()),
            timetableStore: TimetableStore(InMemoryStore()), timetableChanges: TimetableChangeStore(InMemoryStore()),
            workspace: FileManager.default.temporaryDirectory.appendingPathComponent("meal-\(UUID().uuidString)", isDirectory: true),
            clock: { mealNow },
            meals: MealMenuService(store: store, client: client),
            mealSettings: { MealSettings(enabled: true, restaurants: favorites) })
}

private func cachedStore(_ date: String = "2026-11-30") -> MealMenuStore {
    let store = MealMenuStore(InMemoryStore())
    store.save(MealDay(date: DayDate.parse(date)!, fetchedAt: mealNow.epochMilli, rows: MealParser.parse(mealHtml)!), today: DayDate.parse("2026-11-30")!)
    return store
}

@Suite struct MealToolTests {
    @Test func registeredReadOnly() {
        let spec = ToolSpecs.all.first { $0.name == "snu_menu" }
        #expect(spec?.readOnly == true)
        #expect(spec?.inputSchema["properties"]?["meal"]?["enum"]?.array?.compactMap(\.string) == ["breakfast", "lunch", "dinner", "all"])
        #expect(AssistantInstructions.agents.contains("## 학식 메뉴 (`snu_menu`)"))
    }

    @Test func usesCachedMenuFavoritesFirst() async {
        let box = mealToolbox(store: cachedStore())
        let out = parsed(await box.run(name: "snu_menu", argumentsJSON: #"{"meal":"lunch"}"#).text)
        #expect(out.optString("date") == "2026-11-30")
        #expect(out.optString("weekday") == "월")
        let list = out.optJSONArray("restaurants")!
        #expect(list.length() == 2)
        let first = list.optJSONObject(0)!
        #expect(first.optString("name") == "302동식당")
        #expect(first.optBoolean("favorite"))
        #expect(first.optJSONObject("lunch")?.optString("hours") == "11:30~13:30")
        let hall = list.optJSONObject(1)!
        #expect(hall.optJSONObject("lunch")?.optJSONArray("items")?.optString(1) == "콩나물밥&양념장 3,000원 (고기 없음)")
        #expect(hall.optJSONObject("lunch")?.optString("busy") == "11:50~12:20")
        #expect(hall.optJSONObject("breakfast") == nil)
        #expect(out.optJSONArray("my_restaurants")?.optString(0) == "302동식당")
    }

    @Test func filtersRestaurantAndMine() async {
        let box = mealToolbox(store: cachedStore())
        let one = parsed(await box.run(name: "snu_menu", argumentsJSON: #"{"restaurant":"학생 회관"}"#).text)
        #expect(one.optJSONArray("restaurants")?.length() == 1)
        #expect(one.optJSONArray("restaurants")?.optJSONObject(0)?.optJSONObject("dinner") != nil)
        let mine = parsed(await box.run(name: "snu_menu", argumentsJSON: #"{"restaurant":"mine","meal":"dinner"}"#).text)
        // 302동은 저녁 메뉴가 없다
        #expect(mine.optJSONArray("restaurants")?.length() == 0)
        #expect(mine.optString("hint").contains("이날 메뉴가 있는 식당"))
    }

    @Test func rejectsBadArguments() async {
        let box = mealToolbox(store: cachedStore())
        #expect(parsed(await box.run(name: "snu_menu", argumentsJSON: #"{"date":"next month"}"#).text).optString("error").contains("YYYY-MM-DD"))
        #expect(parsed(await box.run(name: "snu_menu", argumentsJSON: #"{"date":"2027-01-30"}"#).text).optString("error").contains("14일 뒤"))
        #expect(parsed(await box.run(name: "snu_menu", argumentsJSON: #"{"meal":"야식"}"#).text).optString("error").contains("meal"))
    }

    @Test func dateWords() throws {
        let today = DayDate.parse("2026-11-30")!
        #expect(try MealToolLogic.date("", today: today) == today)
        #expect(try MealToolLogic.date("내일", today: today) == DayDate.parse("2026-12-01"))
        #expect(try MealToolLogic.date("2026-11-23", today: today) == DayDate.parse("2026-11-23"))
        #expect(throws: EtlException.self) { try MealToolLogic.date("2026-11-22", today: today) }
    }
}

/// 실제 네트워크 대신 MealStub으로 응답을 꾸민다. 같은 처리기를 쓰므로 한 번에 하나씩 돈다.
@Suite(.serialized) struct MealClientTests {
    @Test func fetchesOnlyTheMenuPageWithoutCookiesOrTokens() async throws {
        let seen = SeenRequests()
        MealStub.set { req in
            seen.add(req)
            return (200, [:], mealHtml)
        }
        let store = MealMenuStore(InMemoryStore())
        let box = mealToolbox(store: store)
        let out = parsed(await box.run(name: "snu_menu", argumentsJSON: #"{"date":"tomorrow"}"#).text)
        let reqs = seen.all
        #expect(reqs.count == 1, "snu_menu 결과: \(out)")
        let req = try #require(reqs.first, "snu_menu 결과: \(out)")
        #expect(req.url?.absoluteString == "https://snuco.snu.ac.kr/foodmenu/?date=2026-12-01")
        #expect(req.httpMethod == "GET")
        #expect(req.value(forHTTPHeaderField: "Authorization") == nil)
        #expect(req.value(forHTTPHeaderField: "Cookie") == nil)
        #expect(req.value(forHTTPHeaderField: "User-Agent") == MealClient.USER_AGENT)
        #expect(out.optString("date") == "2026-12-01")
        #expect(out.optJSONArray("restaurants")?.length() == 2)
        // 받은 메뉴는 알림과 같은 저장소에 남는다
        #expect(store.day(DayDate.parse("2026-12-01")!)?.rows.count == 2)
    }

    @Test func refusesRedirectsAndPrivateAddresses() async {
        MealStub.set { _ in (302, ["Location": "https://example.com/"], "") }
        let redirect = MealClient(session: MealStub.session(), resolve: { _ in [[147, 46, 0, 1]] })
        await #expect(throws: EtlException.self) { try await redirect.fetch(DayDate.parse("2026-11-30")!, nowMs: 0) }
        MealStub.set { _ in (200, [:], mealHtml) }
        let lan = MealClient(session: MealStub.session(), resolve: { _ in [[192, 168, 0, 10]] })
        await #expect(throws: EtlException.self) { try await lan.fetch(DayDate.parse("2026-11-30")!, nowMs: 0) }
    }

    @Test func pageWithoutTableIsAnError() async {
        MealStub.set { _ in (200, [:], "<html><body>점검 중이에요</body></html>") }
        let client = MealClient(session: MealStub.session(), resolve: { _ in [[147, 46, 0, 1]] })
        await #expect(throws: EtlException.self) { try await client.fetch(DayDate.parse("2026-11-30")!, nowMs: 0) }
    }

    @Test func fallsBackToCachedMenuWhenOffline() async throws {
        MealStub.set { _ in (500, [:], "") }
        let store = MealMenuStore(InMemoryStore())
        store.save(MealDay(date: DayDate.parse("2026-11-30")!, fetchedAt: mealNow.epochMilli - 7 * 3_600_000, rows: MealParser.parse(mealHtml)!),
                   today: DayDate.parse("2026-11-30")!)
        let service = MealMenuService(store: store, client: MealClient(session: MealStub.session(), resolve: { _ in [[147, 46, 0, 1]] }))
        let r = try await service.day(DayDate.parse("2026-11-30")!, now: mealNow)
        #expect(r.stale)
        #expect(r.day.rows.count == 2)
        #expect(store.failedAt == mealNow.epochMilli)
        // 실패 직후에는 알림용 새로 받기를 건너뛴다
        #expect(await service.refresh([DayDate.parse("2026-11-30")!], now: mealNow) == 0)
    }
}

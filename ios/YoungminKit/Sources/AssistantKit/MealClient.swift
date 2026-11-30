import ETLKit
import Foundation
import NotifyKit

/// 서울대 생협 식단 페이지만 GET하는 클라이언트(2026-11-30, 외부 접속 예외 셋째. 사용자 승인).
///
/// - 주소는 `https://snuco.snu.ac.kr/foodmenu/?date=YYYY-MM-DD` 하나뿐이다([MealClient.url]). 다른 호스트·경로·HTTP는 보내지 않는다.
/// - 리다이렉트는 따라가지 않는다(3xx는 오류). 쿠키 저장소·캐시를 쓰지 않고 토큰·인증 헤더·개인 정보를 보내지 않는다.
///   User-Agent는 개인 정보 없는 일반 값([StudyLogic.USER_AGENT]와 같은 원칙).
/// - 이름이 사설망·루프백 주소로 풀리면 보내지 않는다([StudyLogic.isPublicAddress]).
/// - 응답은 2MB까지(실제 페이지는 약 200KB), 연결·읽기 시간 제한, 앱 전체 동시 1개.
public final class MealClient: @unchecked Sendable {
    public static let HOST = "snuco.snu.ac.kr"
    public static let PATH = "/foodmenu/"
    public static let MAX_BYTES = 2 << 20
    public static let READ_TIMEOUT_MS = 15_000
    public static let USER_AGENT = "Mozilla/5.0 (compatible; CampusMenuReader/1.0)"
    public static let SOURCE = "서울대학교 생활협동조합 식단(snuco.snu.ac.kr)"

    private let session: URLSession
    private let resolve: StudyClient.Resolver
    private static let gate = AsyncGate(1)

    public init(session: URLSession? = nil, resolve: @escaping StudyClient.Resolver = StudyClient.systemResolve) {
        self.session = session ?? MealClient.defaultSession
        self.resolve = resolve
    }

    static let defaultSession: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = TimeInterval(MealClient.READ_TIMEOUT_MS) / 1000
        c.timeoutIntervalForResource = TimeInterval(MealClient.READ_TIMEOUT_MS) / 1000 * 2
        c.httpCookieStorage = nil
        c.httpShouldSetCookies = false
        c.httpCookieAcceptPolicy = .never
        c.urlCache = nil
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        c.httpAdditionalHeaders = [:]
        return URLSession(configuration: c, delegate: StudyNoRedirect(), delegateQueue: nil)
    }()

    /// 그 날의 식단 페이지 주소.
    public static func url(_ date: DayDate) -> URL {
        var c = URLComponents()
        c.scheme = "https"
        c.host = HOST
        c.path = PATH
        c.queryItems = [URLQueryItem(name: "date", value: date.iso)]
        return c.url!
    }

    /// 그 날의 메뉴를 받아 해석한다. 표를 못 찾으면 오류(페이지 모양이 바뀐 것), 식당이 없으면 빈 목록(주말·휴무).
    public func fetch(_ date: DayDate, nowMs: Int64) async throws -> MealDay {
        let html = try await fetchHtml(date)
        guard let rows = MealParser.parse(html) else { throw EtlException("학식 메뉴 페이지 모양이 달라져서 읽지 못했어요") }
        return MealDay(date: date, fetchedAt: nowMs, rows: rows)
    }

    func fetchHtml(_ date: DayDate) async throws -> String {
        let u = Self.url(date)
        // URL.path는 끝의 "/"를 떼므로("/foodmenu") 구성 요소의 경로로 비교한다.
        guard u.scheme == "https", u.host == Self.HOST, URLComponents(url: u, resolvingAgainstBaseURL: false)?.path == Self.PATH else { throw EtlException("허용되지 않은 주소예요") }
        try await Self.gate.acquire()
        defer { Task { await Self.gate.release() } }
        do {
            let addrs = await resolve(Self.HOST)
            if addrs.isEmpty { throw EtlException("생협 사이트 주소를 찾지 못했어요") }
            if addrs.contains(where: { !StudyLogic.isPublicAddress($0) }) { throw EtlException("사설망 주소로 풀리는 곳에는 요청하지 않아요") }
            var req = URLRequest(url: u, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: TimeInterval(Self.READ_TIMEOUT_MS) / 1000)
            req.httpMethod = "GET"
            req.httpShouldHandleCookies = false
            req.setValue(Self.USER_AGENT, forHTTPHeaderField: "User-Agent")
            req.setValue("text/html", forHTTPHeaderField: "Accept")
            let (bytes, resp) = try await session.bytes(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            if (300...399).contains(code) { throw EtlException("생협 사이트가 다른 주소로 보내서 받지 않았어요") }
            if !(200...299).contains(code) { throw EtlException("생협 사이트 응답 오류(\(code))") }
            let data = try await StudyClient.readBounded(bytes, resp, limit: Self.MAX_BYTES, tooBig: "학식 메뉴 페이지가 너무 커요")
            return String(decoding: data, as: UTF8.self)
        } catch let e as EtlException {
            throw e
        } catch is CancellationError {
            throw CancellationError()
        } catch let e as URLError {
            throw EtlException(e.code == .timedOut ? "생협 사이트 응답 시간 초과" : "생협 사이트 연결 실패")
        } catch {
            throw EtlException("생협 사이트 연결 실패")
        }
    }
}

/// 받아 둔 메뉴를 먼저 쓰고, 없거나 오래됐으면 받는다(앱의 알림 예약과 비서 도구가 같이 쓴다).
public final class MealMenuService: @unchecked Sendable {
    public let store: MealMenuStore
    let client: MealClient

    public init(store: MealMenuStore = MealMenuStore(), client: MealClient = MealClient()) {
        self.store = store
        self.client = client
    }

    /// 그 날 메뉴. 받아 둔 것이 [maxAgeMs]보다 새것이면(지난날은 언제나) 그것, 아니면 받는다.
    /// 받기에 실패하면 받아 둔 것이 있으면 그것을 돌려주고(stale = true), 없으면 오류를 낸다.
    public func day(_ date: DayDate, now: Date = Date(), maxAgeMs: Int64 = MealMenuStore.MAX_AGE_MS) async throws -> (day: MealDay, stale: Bool) {
        let nowMs = now.epochMilli
        let today = ZoneClock.localDate(now, EtlLogic.kst)
        if let cached = store.day(date), date < today || nowMs - cached.fetchedAt < maxAgeMs { return (cached, false) }
        do {
            let fresh = try await client.fetch(date, nowMs: nowMs)
            store.save(fresh, today: today)
            return (fresh, false)
        } catch let e as EtlException {
            store.markFailed(nowMs: nowMs)
            if let cached = store.day(date) { return (cached, true) }
            throw e
        }
    }

    /// 알림 예약용: 오래됐거나 없는 날만 받는다(실패 직후면 건너뜀). 받은 날 수를 돌려준다.
    @discardableResult
    public func refresh(_ days: [DayDate], now: Date = Date()) async -> Int {
        let today = ZoneClock.localDate(now, EtlLogic.kst)
        var fetched = 0
        for d in store.stale(days, today: today, nowMs: now.epochMilli) {
            do {
                let fresh = try await client.fetch(d, nowMs: now.epochMilli)
                store.save(fresh, today: today)
                fetched += 1
            } catch {
                store.markFailed(nowMs: now.epochMilli)
                break
            }
        }
        return fetched
    }

    /// 받아 둔 메뉴(날짜 → 메뉴).
    public func cached(_ days: [DayDate]) -> [DayDate: MealDay] {
        var out: [DayDate: MealDay] = [:]
        for d in days { if let m = store.day(d) { out[d] = m } }
        return out
    }
}

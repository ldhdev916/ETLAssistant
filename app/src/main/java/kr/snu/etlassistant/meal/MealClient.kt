package kr.snu.etlassistant.meal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * 외부 접속 예외 셋(2026-11-30, 사용자 결정): 서울대 생협 식단 페이지 하나에 GET만 보낸다.
 *
 * - 주소는 `https://snuco.snu.ac.kr/foodmenu/?date=YYYY-MM-DD`로 고정(호스트·경로·쿼리 모두 [url]이 만든다).
 * - 리다이렉트는 따라가지 않는다(3xx는 오류). 이름이 사설망·루프백 주소로 풀리면 보내지 않는다.
 * - 쿠키·토큰·인증 헤더 없음(쿠키 저장소를 쓰지 않음), User-Agent는 앱·기기·계정 정보 없는 일반 값.
 * - 응답 1MB 상한, 연결 8초·읽기 15초, 앱 전체 동시 1개. 보내는 것은 날짜뿐이다.
 *
 * 안드로이드 API에 의존하지 않는다(Windows 백엔드도 같은 코드를 쓴다).
 */
object MealClient {
    const val HOST = "snuco.snu.ac.kr"
    const val MAX_BYTES = 1 shl 20
    const val CONNECT_TIMEOUT_MS = 8_000
    const val READ_TIMEOUT_MS = 15_000
    const val USER_AGENT = "Mozilla/5.0 (compatible; MealMenuFetcher/1.0)"
    /** 출처 표기(화면·비서 결과). */
    const val SOURCE = "서울대학교 생활협동조합 식단(snuco.snu.ac.kr)"

    private val gate = Semaphore(1, true)

    fun url(date: LocalDate): String = "https://$HOST/foodmenu/?date=$date"

    /** 그날 메뉴를 받아 읽는다. */
    fun fetch(date: LocalDate, nowMs: Long = System.currentTimeMillis()): DayMenu = MealParser.parse(fetchHtml(date), date, nowMs)

    fun fetchHtml(date: LocalDate): String {
        if (!gate.tryAcquire(20, TimeUnit.SECONDS)) throw MealException("다른 학식 메뉴 요청이 끝나지 않았어요")
        try {
            val url = url(date)
            val host = URI(url).host
            val addrs = try { InetAddress.getAllByName(host).toList() } catch (_: IOException) { throw MealException("생협 사이트 주소를 찾지 못했어요") }
            if (addrs.isEmpty() || addrs.any { !isPublic(it) }) throw MealException("사설망 주소로 풀리는 곳에는 요청하지 않아요")
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html")
                setRequestProperty("Accept-Encoding", "identity")
            }
            try {
                val code = c.responseCode
                if (code !in 200..299) throw MealException("생협 사이트 응답 오류($code)")
                if (c.contentLengthLong > MAX_BYTES) throw MealException("생협 페이지가 너무 커요")
                val out = ByteArrayOutputStream()
                c.inputStream.use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_BYTES) throw MealException("생협 페이지가 너무 커요")
                        out.write(buf, 0, n)
                    }
                }
                return String(out.toByteArray(), Charsets.UTF_8)
            } finally {
                c.disconnect()
            }
        } catch (e: MealException) {
            throw e
        } catch (_: java.net.SocketTimeoutException) {
            throw MealException("생협 사이트 응답 시간 초과")
        } catch (e: IOException) {
            throw MealException("생협 사이트 연결 실패(${e.javaClass.simpleName})")
        } finally {
            gate.release()
        }
    }

    /** Codex 프록시·공개 자료와 같은 규칙: 루프백·사설·링크 로컬·멀티캐스트·IPv6 ULA는 거부. */
    fun isPublic(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val b = address.address
        if (b.size == 16 && (b[0].toInt() and 0xfe) == 0xfc) return false
        return true
    }
}

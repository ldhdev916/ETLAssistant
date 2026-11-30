package kr.snu.etlassistant.phase0

/**
 * 배포 경로에 따라 갈리는 동작(app/build.gradle.kts의 flavor `direct`/`play`, 2026-11-30).
 * 컴파일 때 정해지는 상수라 release 빌드(R8)에서는 꺼진 쪽 코드가 빠진다.
 */
object Dist {
    /** Google Play 빌드(applicationId `io.github.manig235.youngmini`). */
    const val PLAY: Boolean = BuildConfig.PLAY

    /** GitHub Release로 새 버전을 확인하고 알리는가(`update/`). Play 빌드는 스토어 밖 자체 업데이트 금지라 false. */
    const val SELF_UPDATE: Boolean = BuildConfig.SELF_UPDATE
}

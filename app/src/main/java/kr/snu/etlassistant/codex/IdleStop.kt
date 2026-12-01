package kr.snu.etlassistant.codex

/**
 * 화면이 없을 때 Codex를 멈출지 정하는 순수 판정([CodexSession]이 쓴다).
 *
 * 0.3.4~0.4.1에는 멈춤 → 정리(`teardown`) → 메인 스레드에 "답하는 대화가 바뀜" → "답하는 대화가 없으니 멈춤" →
 * 다시 정리 … 가 끝없이 돌았다. 채팅 화면을 한 번 열었다 닫으면 프로세스가 죽을 때까지 메인 스레드와
 * `codex-session` 스레드가 쉬지 않고 CPU를 썼다(2026-12-01 S22 실측: 5시간 17분 동안 CPU 7시간 56분).
 * 그래서 (1) 이미 멈춰 있으면 다시 정리하지 않고, (2) 답하던 대화가 실제로 모두 끝났을 때만 멈춤을 요청한다.
 */
internal object IdleStop {

    /** 멈춤 요청을 받았을 때 실제로 정리할지. 화면·답변·로그인이 없고([idle]) 아직 멈추지 않았을 때만. */
    fun shouldTeardown(idle: Boolean, alreadyStopped: Boolean): Boolean = idle && !alreadyStopped

    /**
     * 답하는 대화 목록이 바뀐 뒤 멈춤을 요청할지. 답하던 대화가 있다가([wasRunning]) 모두 끝났을 때만.
     * 정리가 대화 목록을 비운 뒤 다시 불려도(답하던 대화가 없었으면) 멈춤을 또 요청하지 않는다.
     */
    fun stopAfterTurnsChanged(anyRunning: Boolean, wasRunning: Boolean): Boolean = !anyRunning && wasRunning

    /**
     * `restart`가 정리한 뒤 다시 띄울지. Codex가 필요한 화면([needsCodex])이 붙어 있을 때만(정리가 답변·로그인도 끝내므로 화면만 본다).
     * 화면 없이 띄우면 다음에 화면이 붙었다 떨어질 때까지 아무도 멈추지 않는다(설정에서 토큰 확인 중 홈으로 나간 경우 등).
     */
    fun startAfterRestart(hasScreen: Boolean): Boolean = hasScreen

    /**
     * 붙은 화면 중 Codex가 필요한 것이 있는가(2026-12-01). 채팅 화면이 홈만 보이고 있으면 필요 없다(대화를 열 때 켠다).
     * 설정·첫 실행 안내처럼 채팅 화면이 아닌 화면은 늘 필요하다. [screens]는 붙은 화면 수, [chatScreens]는 그중 채팅 화면 수.
     */
    fun needsCodex(screens: Int, chatScreens: Int, homeShown: Boolean): Boolean =
        screens > chatScreens || (chatScreens > 0 && !homeShown)
}

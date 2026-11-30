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
}

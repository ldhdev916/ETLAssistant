package kr.snu.etlassistant.codex

import org.junit.Assert.*
import org.junit.Test

/**
 * 화면이 없을 때의 자동 정지(2026-12-01). 0.3.4~0.4.1은 정리(teardown) 끝의 "답하는 대화가 바뀜"이 다시 멈춤을 요청해
 * 정리가 끝없이 돌았다. [CodexSession]의 메인 스레드·`codex-session` 스레드 사이 흐름을 하나의 대기열로 흉내 내어,
 * 멈춤이 한 번으로 끝나는지 본다.
 */
class IdleStopTest {

    private class Sim(
        val shouldTeardown: (idle: Boolean, stopped: Boolean) -> Boolean = IdleStop::shouldTeardown,
        val stopAfterTurns: (any: Boolean, wasRunning: Boolean) -> Boolean = IdleStop::stopAfterTurnsChanged,
        val startAfterRestart: (hasScreen: Boolean) -> Boolean = IdleStop::startAfterRestart,
    ) {
        sealed interface Ev
        object IdleStopRun : Ev // main: idleStop
        object ControlStop : Ev // codex-session: stopIfIdle 본문
        object TurnsChanged : Ev // main: turnsChanged
        object RestartControl : Ev // codex-session: restart 본문(정리)
        object RestartMain : Ev // main: restart 뒤 다시 띄울지

        var screens = 1
        var turns = 0
        var turnHold = false
        var stopped = false
        var teardowns = 0
        var restarts = 0
        val queue = ArrayDeque<Ev>()

        fun idle() = screens == 0 && turns == 0

        fun startTurn() { turns++; stopped = false; queue += TurnsChanged }
        fun finishTurn() { turns--; queue += TurnsChanged }
        fun detach() { screens--; if (screens == 0) queue += IdleStopRun }
        fun attach() { screens++ }
        fun restart() { queue += RestartControl }

        /** 대기열이 빌 때까지 돌린다. [limit] 안에 끝나지 않으면 false. */
        fun run(limit: Int = 1_000): Boolean {
            var steps = 0
            while (queue.isNotEmpty()) {
                if (++steps > limit) return false
                when (queue.removeFirst()) {
                    IdleStopRun -> if (idle()) queue += ControlStop
                    ControlStop -> if (shouldTeardown(idle(), stopped)) {
                        teardowns++
                        turns = 0
                        stopped = true
                        queue += TurnsChanged // teardown이 main.post { turnsChanged() }
                        if (screens > 0) restarts++
                    }
                    RestartControl -> {
                        teardowns++
                        turns = 0
                        stopped = true
                        queue += TurnsChanged
                        queue += RestartMain
                    }
                    RestartMain -> if (startAfterRestart(screens > 0)) { stopped = false; restarts++ }
                    TurnsChanged -> {
                        val any = turns > 0
                        val wasRunning = turnHold
                        turnHold = any
                        if (stopAfterTurns(any, wasRunning) && idle()) queue += IdleStopRun
                    }
                }
            }
            return true
        }
    }

    @Test fun closingTheLastScreenStopsOnce() {
        val s = Sim()
        s.detach()
        assertTrue("정리가 끝없이 돈다", s.run())
        assertEquals(1, s.teardowns)
        assertTrue(s.stopped)
    }

    @Test fun answerRunningWhenScreenClosesStopsOnceWhenItEnds() {
        val s = Sim()
        s.startTurn()
        assertTrue(s.run())
        s.detach()
        assertTrue(s.run())
        assertEquals("답하는 동안은 멈추지 않는다", 0, s.teardowns)
        s.finishTurn()
        assertTrue("정리가 끝없이 돈다", s.run())
        assertEquals(1, s.teardowns)
    }

    @Test fun screenReturningBeforeTheQueuedStopKeepsCodex() {
        val s = Sim()
        s.detach()
        s.queue.removeFirst() // IdleStopRun
        s.queue += Sim.ControlStop
        s.attach()
        assertTrue(s.run())
        assertEquals(0, s.teardowns)
    }

    @Test fun oldRulesLoopForever() {
        // 0.4.1까지의 판정: 이미 멈췄는지 보지 않고, 답하던 대화가 없어도 멈춤을 요청했다.
        val s = Sim(shouldTeardown = { idle, _ -> idle }, stopAfterTurns = { any, _ -> !any })
        s.detach()
        assertFalse(s.run(limit = 1_000))
        assertTrue(s.teardowns > 100)
    }

    @Test fun eachGuardAloneEndsTheLoop() {
        val onlyStopped = Sim(stopAfterTurns = { any, _ -> !any })
        onlyStopped.detach()
        assertTrue(onlyStopped.run())
        assertEquals(1, onlyStopped.teardowns)
        val onlyTransition = Sim(shouldTeardown = { idle, _ -> idle })
        onlyTransition.detach()
        assertTrue(onlyTransition.run())
        assertEquals(1, onlyTransition.teardowns)
    }

    @Test fun restartWithoutScreenStaysStopped() {
        // 설정에서 토큰을 확인하는 동안 홈으로 나감 → 화면이 떨어져 멈춤 → 확인이 끝나 restart.
        val s = Sim()
        s.detach()
        assertTrue(s.run())
        s.restart()
        assertTrue(s.run())
        assertTrue("화면이 없는데 다시 띄웠다", s.stopped)
        assertEquals(0, s.restarts)
    }

    @Test fun restartWithScreenStartsAgain() {
        val s = Sim()
        s.restart()
        assertTrue(s.run())
        assertFalse(s.stopped)
        assertEquals(1, s.restarts)
        assertEquals(1, s.teardowns)
    }

    @Test fun oldRestartLeftCodexRunningWithoutScreen() {
        // 0.4.2까지: 화면이 없어도 다시 띄웠고, 답변·로그인이 없으면 아무도 멈추지 않았다.
        val s = Sim(startAfterRestart = { true })
        s.detach()
        assertTrue(s.run())
        s.restart()
        assertTrue(s.run())
        assertEquals(0, s.screens)
        assertFalse(s.stopped)
    }

    @Test fun homeScreenThatNeverStartedCodexDetachesQuietly() {
        // 2026-12-01: 홈만 보는 채팅 화면은 Codex를 켜지 않는다. 켜지 않은 채 붙었다 떨어져도 정리하지 않고 끝난다.
        val s = Sim().apply { stopped = true }
        s.detach()
        assertTrue(s.run())
        assertEquals(0, s.teardowns)
        assertEquals(0, s.restarts)
        assertTrue(s.stopped)
    }

    @Test fun onlyHomeDoesNotNeedCodex() {
        assertFalse(IdleStop.needsCodex(screens = 0, chatScreens = 0, homeShown = false))
        assertFalse(IdleStop.needsCodex(screens = 1, chatScreens = 1, homeShown = true))
        assertTrue(IdleStop.needsCodex(screens = 1, chatScreens = 1, homeShown = false))
        // 홈 위에 설정이 붙어 있으면(설정의 restart) 필요하다.
        assertTrue(IdleStop.needsCodex(screens = 2, chatScreens = 1, homeShown = true))
        assertTrue(IdleStop.needsCodex(screens = 1, chatScreens = 0, homeShown = true))
    }

    @Test fun decisions() {
        assertTrue(IdleStop.shouldTeardown(idle = true, alreadyStopped = false))
        assertFalse(IdleStop.shouldTeardown(idle = true, alreadyStopped = true))
        assertFalse(IdleStop.shouldTeardown(idle = false, alreadyStopped = false))
        assertTrue(IdleStop.stopAfterTurnsChanged(anyRunning = false, wasRunning = true))
        assertFalse(IdleStop.stopAfterTurnsChanged(anyRunning = false, wasRunning = false))
        assertFalse(IdleStop.stopAfterTurnsChanged(anyRunning = true, wasRunning = true))
        assertFalse(IdleStop.stopAfterTurnsChanged(anyRunning = true, wasRunning = false))
        assertTrue(IdleStop.startAfterRestart(hasScreen = true))
        assertFalse(IdleStop.startAfterRestart(hasScreen = false))
    }
}

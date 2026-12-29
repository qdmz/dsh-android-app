package com.qdmz.dsh.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.1.13 快照 / Git 拉取：四类 pull 错误码友好中文 + 旧宿主 404 降级识别。 */
class SnapshotGitErrorTest {
    private fun err(status: Int, code: String, endpoint: String) =
        ApiError(status, code, "host said so").apply { this.endpoint = endpoint }

    @Test fun pullErrorCodesAreFriendlyChinese() {
        assertTrue(err(409, "DIRTY", "/git/pull").userText().contains("未提交"))
        assertTrue(err(409, "NO_UPSTREAM", "/git/pull").userText().contains("上游"))
        assertTrue(err(409, "DIVERGED", "/git/pull").userText().contains("分叉"))
        assertTrue(err(409, "AUTH_FAILED", "/git/pull").userText().contains("认证失败"))
    }

    @Test fun pushErrorCodesAreFriendlyChinese() {
        assertTrue(err(409, "NON_FAST_FORWARD", "/git/push").userText().contains("先拉取"))
        assertTrue(err(409, "REJECTED", "/git/push").userText().contains("不会强推"))
        assertTrue(err(409, "PUSH_REJECTED", "/git/push").userText().contains("受保护分支"))
        assertTrue(err(409, "NO_UPSTREAM", "/git/push").userText().contains("上游"))
    }

    @Test fun oldHost404Degrades() {
        val snap = err(404, "", "/snapshots/list")
        assertTrue(snap.isOldHostFeature)
        assertTrue(snap.userText().contains("dsh-mobile-devtools"))
        val pull = err(404, "not-found", "/git/pull")
        assertTrue(pull.isOldHostFeature)
        assertTrue(pull.userText().contains("dsh-mobile-devtools"))
    }

    /** v1.1.19：devtools 默认 CDP 9223 与服务器浏览器 9222 不一致时给出可照做的修法。 */
    @Test fun browserUnavailableExplainsCdpPort() {
        val e = err(503, "BROWSER_UNAVAILABLE", "devtools browser/console")
        assertTrue(e.userText().contains("DSH_BROWSER_CDP=http://127.0.0.1:9222"))
        // devtools 通路自己的 404 不能再被当成「移动插件旧」去回落，避免来回绕
        assertFalse(err(404, "not-found", "devtools snapshots/list").isOldHostFeature)
    }

    @Test fun other404IsNotOldHost() {
        assertFalse(err(404, "", "/session/file").isOldHostFeature)
        assertFalse(err(409, "DIRTY", "/git/pull").isOldHostFeature)
    }
}

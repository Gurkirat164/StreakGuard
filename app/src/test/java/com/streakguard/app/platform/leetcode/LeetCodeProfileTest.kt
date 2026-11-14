package com.streakguard.app.platform.leetcode

import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LeetCodeProfileTest {
    private val api = LeetCodeApi(OkHttpClient())

    @Test fun usernameValidityIsIndependentOfSubmissionVisibility() {
        for (history in listOf("null", "[]")) {
            assertEquals(true, api.parseProfileExists(JSONObject("""{"data":{"matchedUser":{"username":"test"},"recentAcSubmissionList":$history}}""")))
        }
        assertEquals(true, api.parseProfileExists(JSONObject("""{"data":{"matchedUser":{"username":"test"}}}""")))
        assertEquals(false, api.parseProfileExists(JSONObject("""{"data":{"matchedUser":null}}""")))
        assertNull(api.parseProfileExists(JSONObject("{}")))
    }

    @Test fun liveMissingProfileResponseIsInvalidRatherThanUnavailable() {
        val response = JSONObject("""{"errors":[{"message":"That user does not exist.","path":["matchedUser"],"extensions":{"handled":true,"skip_sentry":true}}],"data":{"matchedUser":null}}""")
        assertEquals(ProfileAccess.NOT_FOUND, api.parseProfileAccess(response))
    }

    @Test fun serverAndRateLimitErrorsAreNotInvalidUsernames() {
        for (message in listOf("Internal server error", "Too many requests")) {
            val response = JSONObject().put("errors", org.json.JSONArray()
                .put(JSONObject().put("message", message).put("path", org.json.JSONArray().put("matchedUser"))))
                .put("data", JSONObject().put("matchedUser", JSONObject.NULL))
            assertEquals(ProfileAccess.UNAVAILABLE, api.parseProfileAccess(response))
        }
    }

    @Test fun validProfileAndExplicitMissingProfileAreDistinct() {
        assertEquals(ProfileAccess.NO_SUBMISSIONS, api.parseProfileAccess(JSONObject("""{"data":{"matchedUser":{"username":"LeetCode"},"recentAcSubmissionList":[]}}""")))
        assertEquals(ProfileAccess.NOT_FOUND, api.parseProfileAccess(JSONObject("""{"data":{"matchedUser":null}}""")))
    }

    @Test fun incompleteAndMalformedResponsesRemainUnverified() {
        for (json in listOf("{}", """{"data":{}}""", """{"data":{"matchedUser":{}}}""", """{"data":{"matchedUser":"unexpected"}}""")) {
            assertEquals(ProfileAccess.UNAVAILABLE, api.parseProfileAccess(JSONObject(json)))
        }
    }

    @Test fun existingProfileWithNullSubmissionDataIsInaccessible() {
        assertEquals(ProfileAccess.RESTRICTED, api.parseProfileAccess(JSONObject("""{"data":{"matchedUser":{"username":"test"},"recentAcSubmissionList":null}}""")))
    }

    @Test fun visibleSubmissionsVerifyAccess() {
        assertEquals(ProfileAccess.PUBLIC, api.parseProfileAccess(JSONObject("""{"data":{"matchedUser":{"username":"test"},"recentAcSubmissionList":[{"titleSlug":"two-sum","timestamp":"1730000000"}]}}""")))
    }

    @Test fun missingOrMalformedSubmissionDataDoesNotVerifyAccess() {
        for (value in listOf("{}", "[{}]", "[{\"titleSlug\":\"two-sum\",\"timestamp\":\"bad\"}]")) {
            assertEquals(ProfileAccess.UNAVAILABLE, api.parseProfileAccess(JSONObject("""{"data":{"matchedUser":{"username":"test"},"recentAcSubmissionList":$value}}""")))
        }
        assertEquals(ProfileAccess.UNAVAILABLE, api.parseProfileAccess(JSONObject("""{"data":{"matchedUser":{"username":"test"}}}""")))
    }

    @Test fun serverErrorsWithNullSubmissionsRemainRetryable() {
        assertEquals(ProfileAccess.UNAVAILABLE, api.parseProfileAccess(JSONObject("""{"errors":[{"message":"Internal server error","path":["recentAcSubmissionList"]}],"data":{"matchedUser":{"username":"test"},"recentAcSubmissionList":null}}""")))
    }

    @Test fun hiddenEmptyAndMalformedHistoryCannotBecomeIncompleteChallenge() {
        for (history in listOf("null", "[]", "[{}]", "[{\"titleSlug\":\"two-sum\",\"timestamp\":\"bad\"}]")) {
            assertNull(api.parseRecentSubmissions(JSONObject("""{"data":{"recentAcSubmissionList":$history}}""")))
        }
        assertEquals(listOf(Submission("two-sum", 1730000000L)), api.parseRecentSubmissions(JSONObject("""{"data":{"recentAcSubmissionList":[{"titleSlug":"two-sum","timestamp":"1730000000"}]}}""")))
    }
}

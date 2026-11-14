package com.streakguard.app.domain

import kotlinx.coroutines.runBlocking
import com.streakguard.app.platform.leetcode.ProfileAccess
import org.junit.Assert.*
import org.junit.Test

class UsernameManagerTest {
    private class Fixture {
        var account = UsernameAccount("old", "old-revision", UsernameStatus.VALID)
        var response: Boolean? = true
        var saves = 0
        var queued = 0
        var notifications = 0
        var applications = 0
        var cachedAccount: String? = "old"
        var duringLookup: (() -> Unit)? = null
        var access = ProfileAccess.PUBLIC
        var accessChecks = 0
        var accessApplications = 0
        var savedAccess: ProfileAccess? = null
        var duringAccess: (() -> Unit)? = null
        val manager = UsernameManager(
            profileExists = { duringLookup?.invoke(); response },
            saveAccount = { name, verified ->
                saves++
                account = UsernameAccount(name, "revision-$saves", if (verified) UsernameStatus.VALID else UsernameStatus.PENDING)
                cachedAccount = null
            },
            readAccount = { account },
            completeValidation = { expected, valid ->
                applications++
                if (account == expected && account.status == UsernameStatus.PENDING) {
                    account = account.copy(status = if (valid) UsernameStatus.VALID else UsernameStatus.INVALID)
                    if (!valid) notifications++
                }
            },
            enqueueRefresh = { queued++ },
            checkProfileAccess = { accessChecks++; duringAccess?.invoke(); access },
            completeAccessCheck = { _, result -> accessApplications++; savedAccess = result },
        )
    }

    @Test fun onlineInvalidCandidatePreservesExistingAccountAndCache() = runBlocking {
        val f = Fixture().apply { response = false }
        assertEquals(UsernameSaveResult.INVALID, f.manager.save("bad"))
        assertEquals("old", f.account.username)
        assertEquals("old", f.cachedAccount)
        assertEquals(0, f.saves)
        assertEquals(0, f.queued)
    }

    @Test fun onlineValidCandidateClearsOldCacheAndQueuesFreshData() = runBlocking {
        val f = Fixture()
        assertEquals(UsernameSaveResult.SAVED, f.manager.save("new"))
        assertEquals(UsernameStatus.VALID, f.account.status)
        assertEquals("new", f.account.username)
        assertNull(f.cachedAccount)
        assertEquals(1, f.queued)
    }

    @Test fun offlineSavePersistsPendingAccountAndQueuesRecovery() = runBlocking {
        val f = Fixture().apply { response = null }
        assertEquals(UsernameSaveResult.PENDING, f.manager.save("new"))
        assertEquals(UsernameStatus.PENDING, f.account.status)
        assertNull(f.cachedAccount)
        assertEquals(1, f.queued)
        assertFalse(f.manager.validatePending())
        assertEquals(UsernameStatus.PENDING, f.account.status)
        assertEquals(0, f.notifications)
    }

    @Test fun recoveredNetworkValidatesPendingAccount() = runBlocking {
        val f = Fixture().apply { response = null }
        f.manager.save("new")
        f.response = true
        assertTrue(f.manager.validatePending())
        assertEquals(UsernameStatus.VALID, f.account.status)
        assertEquals(0, f.notifications)
    }

    @Test fun confirmedInvalidPendingAccountNotifiesOnlyOnce() = runBlocking {
        val f = Fixture().apply { response = null }
        f.manager.save("bad")
        f.response = false
        assertTrue(f.manager.validatePending())
        assertTrue(f.manager.validatePending())
        assertEquals(UsernameStatus.INVALID, f.account.status)
        assertEquals(1, f.notifications)
        assertEquals(1, f.applications)
    }

    @Test fun accountChangedDuringValidationIgnoresStaleResult() = runBlocking {
        val f = Fixture().apply { response = null }
        f.manager.save("first")
        f.response = false
        f.duringLookup = { f.account = UsernameAccount("second", "new-revision", UsernameStatus.PENDING) }
        assertTrue(f.manager.validatePending())
        assertEquals("second", f.account.username)
        assertEquals(0, f.applications)
        assertEquals(0, f.notifications)
    }

    @Test fun sameUsernameWithNewRevisionDoesNotReceiveOldValidation() = runBlocking {
        val f = Fixture().apply { response = null }
        f.manager.save("same")
        f.response = false
        f.duringLookup = { f.account = f.account.copy(revision = "re-added") }
        assertTrue(f.manager.validatePending())
        assertEquals(UsernameStatus.PENDING, f.account.status)
        assertEquals(0, f.applications)
    }

    @Test fun existingValidAndEmptyAccountsDoNotNeedDeferredLookup() = runBlocking {
        val f = Fixture()
        f.duringLookup = { fail("Unexpected lookup") }
        assertTrue(f.manager.validatePending())
        f.account = UsernameAccount("", "", UsernameStatus.PENDING)
        assertTrue(f.manager.validatePending())
    }

    @Test fun usernameSaveChecksOnlyExistenceEvenWhenHistoryIsHiddenOrEmpty() = runBlocking {
        for (access in listOf(ProfileAccess.RESTRICTED, ProfileAccess.NO_SUBMISSIONS)) {
            val f = Fixture().apply { this.access = access }
            assertEquals(UsernameSaveResult.SAVED, f.manager.save("new"))
            assertEquals("new", f.account.username)
            assertEquals(UsernameStatus.VALID, f.account.status)
            assertEquals(0, f.accessChecks)
            assertEquals(1, f.queued)
            assertTrue(f.manager.checkSavedProfileAccess())
            assertEquals(access, f.savedAccess)
            assertEquals(UsernameStatus.VALID, f.account.status)
        }
    }

    @Test fun privacyCheckRecoversAfterSettingsAreFixed() = runBlocking {
        val f = Fixture().apply { access = ProfileAccess.RESTRICTED }
        assertTrue(f.manager.checkSavedProfileAccess())
        assertEquals(ProfileAccess.RESTRICTED, f.savedAccess)
        f.access = ProfileAccess.PUBLIC
        assertTrue(f.manager.checkSavedProfileAccess())
        assertEquals(ProfileAccess.PUBLIC, f.savedAccess)
    }

    @Test fun privacyNetworkFailureIsRetryableAndPreservesLastResult() = runBlocking {
        val f = Fixture().apply { access = ProfileAccess.RESTRICTED }
        f.manager.checkSavedProfileAccess()
        f.access = ProfileAccess.UNAVAILABLE
        assertFalse(f.manager.checkSavedProfileAccess())
        assertEquals(ProfileAccess.RESTRICTED, f.savedAccess)
        assertEquals(1, f.accessApplications)
    }

    @Test fun changedAccountDoesNotReceiveOldPrivacyResult() = runBlocking {
        val f = Fixture().apply {
            duringAccess = { account = account.copy(revision = "new-revision") }
        }
        assertTrue(f.manager.checkSavedProfileAccess())
        assertEquals(0, f.accessApplications)
    }

    @Test fun pendingInvalidAndEmptyAccountsDoNotRunPrivacyChecks() = runBlocking {
        val f = Fixture()
        for (status in listOf(UsernameStatus.PENDING, UsernameStatus.INVALID)) {
            f.account = f.account.copy(status = status)
            assertTrue(f.manager.checkSavedProfileAccess())
        }
        f.account = UsernameAccount("", "", UsernameStatus.VALID)
        assertTrue(f.manager.checkSavedProfileAccess())
        assertEquals(0, f.accessChecks)
    }
}

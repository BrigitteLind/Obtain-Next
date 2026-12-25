package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppListAccess
import dev.bikram.obtainnext.data.NotificationAccess
import dev.bikram.obtainnext.data.PermissionPrompt
import dev.bikram.obtainnext.data.PermissionState
import dev.bikram.obtainnext.data.appListAccess
import dev.bikram.obtainnext.data.notificationAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionHelperTest {
    @Test fun onlyFirstRunPromptsAutomaticallyEvenWhenPermissionsAreMissing() {
        for (status in NotificationAccess.entries) {
            assertEquals(PermissionPrompt.FIRST_RUN, PermissionState.onLaunch(false, status).prompt)
            assertNull(PermissionState.onLaunch(true, status).prompt)
        }
    }

    @Test fun notificationGrantAloneNeverEnablesBackgroundChecks() {
        val granted = PermissionState.onLaunch(false, NotificationAccess.ALLOWED)
        assertFalse(granted.enableBackgroundChecks)
        assertFalse(granted.copy(prompt = PermissionPrompt.MANAGE).enableBackgroundChecks)
        assertFalse(granted.copy(prompt = null).enableBackgroundChecks)
        val requested = granted.copy(prompt = PermissionPrompt.BACKGROUND_CHECKS)
        assertTrue(requested.enableBackgroundChecks)
        assertFalse(requested.copy(notifications = NotificationAccess.REQUEST).enableBackgroundChecks)
        assertFalse(requested.copy(notifications = NotificationAccess.CHANNEL_SETTINGS).enableBackgroundChecks)
    }

    @Test fun api33RequestsOnceThenOffersSettingsAfterDenial() {
        for (sdk in listOf(33, 37)) {
            assertEquals(NotificationAccess.REQUEST, notificationAccess(sdk, false, false, false, false))
            assertEquals(NotificationAccess.APP_SETTINGS, notificationAccess(sdk, false, true, false, false))
            assertEquals(NotificationAccess.APP_SETTINGS, notificationAccess(sdk, false, true, true, false))
            assertEquals(NotificationAccess.ALLOWED, notificationAccess(sdk, true, true, true, false))
        }
    }

    @Test fun olderAndroidNeverRequestsNotificationPermission() {
        for (sdk in listOf(26, 32)) {
            assertEquals(NotificationAccess.ALLOWED, notificationAccess(sdk, false, false, true, false))
            assertEquals(NotificationAccess.APP_SETTINGS, notificationAccess(sdk, false, false, false, false))
        }
    }

    @Test fun blockedAppTakesPrecedenceOverMutedChannel() {
        assertEquals(NotificationAccess.APP_SETTINGS, notificationAccess(33, true, false, false, true))
        assertEquals(NotificationAccess.CHANNEL_SETTINGS, notificationAccess(33, true, false, true, true))
        assertEquals(NotificationAccess.CHANNEL_SETTINGS, notificationAccess(26, false, false, true, true))
    }

    @Test fun missingSelfEmptyAndSelfOnlyAppListsAreRestricted() {
        assertEquals(AppListAccess.RESTRICTED, appListAccess(false, false, false))
        assertEquals(AppListAccess.RESTRICTED, appListAccess(false, true, true))
        assertEquals(AppListAccess.RESTRICTED, appListAccess(true, false, false))
    }

    @Test fun noOtherUserAppsOnFreshDeviceIsNotDefiniteDenial() {
        assertEquals(AppListAccess.SYSTEM_ONLY, appListAccess(true, false, true))
        assertEquals(AppListAccess.READABLE, appListAccess(true, true, true))
    }
}

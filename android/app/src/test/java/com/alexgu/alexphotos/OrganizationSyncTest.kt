package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test

class OrganizationSyncTest {
    private val trip = CustomAlbums().add("Trip", listOf("a", "b"))
    private val hidden = LockedPictures().lock(listOf("c"))
    private val onPhone = Organization(trip, hidden)

    @Test
    fun aServerThatHasNeverSavedAnythingGetsWhatThePhoneHas() {
        val decision = decideSync(onPhone, pendingOnPhone = false, server = ServerOrganization.NEVER_SAVED)
        assertEquals(SyncDecision.SendPhoneCopy, decision)
    }

    @Test
    fun aPhoneWithNothingHasNothingToSendToANewServer() {
        val decision = decideSync(Organization(), pendingOnPhone = false, server = ServerOrganization.NEVER_SAVED)
        assertEquals(SyncDecision.Nothing, decision)
    }

    @Test
    fun whatTheServerHasWinsSoAChangeFromTheWebsiteShowsUpOnThePhone() {
        val fromWebsite = Organization(CustomAlbums().add("Pets", listOf("d")), LockedPictures())
        val decision = decideSync(onPhone, pendingOnPhone = false, server = ServerOrganization(true, fromWebsite))
        assertEquals(SyncDecision.UseServerCopy(fromWebsite), decision)
    }

    @Test
    fun nothingHappensWhenBothAlreadyAgree() {
        val decision = decideSync(onPhone, pendingOnPhone = false, server = ServerOrganization(true, onPhone))
        assertEquals(SyncDecision.Nothing, decision)
    }

    @Test
    fun aChangeThatNeverReachedTheServerIsSentInsteadOfBeingOverwritten() {
        val older = Organization(CustomAlbums().add("Trip", listOf("a")), LockedPictures())
        val decision = decideSync(onPhone, pendingOnPhone = true, server = ServerOrganization(true, older))
        assertEquals(SyncDecision.SendPhoneCopy, decision)
    }

    @Test
    fun anEmptiedPhoneSendsItsEmptyListWhenAChangeIsWaiting() {
        val decision = decideSync(Organization(), pendingOnPhone = true, server = ServerOrganization(true, onPhone))
        assertEquals(SyncDecision.SendPhoneCopy, decision)
    }
}

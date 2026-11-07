package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.DatabaseConnection;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.presentation.UserErrorMessages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerProfileDraftTest {
    @BeforeEach void setup() { DatabaseConnection.resetConnectionState(); }
    @AfterEach void cleanup() { DatabaseConnection.resetConnectionState(); }
    private static User saved() {
        User saved = new User("customer", "pass", Role.Customer, "Saved Name", "111", 32.22, 35.25);
        saved.setAddress("Saved private pin");
        return saved;
    }
    private static void assertProfile(User expected, User actual) {
        assertEquals(expected.getUsername(), actual.getUsername()); assertEquals(expected.getPassword(), actual.getPassword());
        assertEquals(expected.getRole(), actual.getRole()); assertEquals(expected.getFullName(), actual.getFullName());
        assertEquals(expected.getPhone(), actual.getPhone()); assertEquals(expected.getAddress(), actual.getAddress());
        assertEquals(expected.getLatitude(), actual.getLatitude()); assertEquals(expected.getLongitude(), actual.getLongitude());
    }

    @Test void draftAndEverySaveSnapshotAreIsolatedFromTheSavedUserAndEachOther() {
        User saved = saved(); var draft = new CustomerProfileDraft(saved);
        draft.setName(" Typed Name "); draft.setPhone(" 222 ");
        User first = draft.toUser(); assertNotSame(saved, first);
        assertEquals("Typed Name", first.getFullName()); assertEquals("222", first.getPhone());
        assertEquals(" Typed Name ", draft.name()); assertEquals(" 222 ", draft.phone());
        first.setFullName("Changed candidate"); first.setAddress("Elsewhere"); first.setLatitude(0.0);
        assertEquals("Typed Name", draft.toUser().getFullName());
        assertEquals("Saved private pin", draft.toUser().getAddress()); assertEquals(32.22, draft.toUser().getLatitude());
        assertProfile(saved(), saved);
        saved.setFullName("External saved-name change"); saved.setLatitude(1.0);
        assertEquals("Typed Name", draft.toUser().getFullName()); assertEquals(32.22, draft.toUser().getLatitude());
    }

    @Test void selectingALocationPreservesEditsMadeBeforeAndDuringResolution() {
        User saved = saved(); var draft = new CustomerProfileDraft(saved);
        draft.setName("Typed before map"); draft.setPhone("222");
        var request = draft.beginLocation(true, 31.5, 35.5);
        draft.setName("Typed while resolving"); draft.setPhone("333");
        assertTrue(draft.acceptLocation(request, "  Selected private pin  "));
        User candidate = draft.toUser();
        assertEquals("Typed while resolving", candidate.getFullName()); assertEquals("333", candidate.getPhone());
        assertEquals("Selected private pin", draft.address()); assertEquals("Selected private pin", candidate.getAddress());
        assertEquals(31.5, candidate.getLatitude()); assertEquals(35.5, candidate.getLongitude());
        assertFalse(draft.isResolvingLocation()); assertProfile(saved(), saved);
    }

    @Test void cancellingTheMapOrConfirmingWithoutAPointLeavesAllDraftFieldsUnchanged() {
        var draft = new CustomerProfileDraft(saved()); draft.setName("Typed"); draft.setPhone("222");
        var chosen = draft.beginLocation(true, 31.5, 35.5); draft.acceptLocation(chosen, "Selected pin");
        User before = draft.toUser();
        assertNull(draft.beginLocation(false, 0.0, 0.0)); assertProfile(before, draft.toUser());
        assertNull(draft.beginLocation(true, null, 0.0)); assertProfile(before, draft.toUser());
        assertNull(draft.beginLocation(false, Double.NaN, Double.POSITIVE_INFINITY));
        assertProfile(before, draft.toUser());
        var pending = draft.beginLocation(true, 32.0, 35.0);
        assertNull(draft.beginLocation(false, 1.0, 1.0)); assertTrue(draft.isCurrent(pending));
        assertTrue(draft.acceptLocation(pending, "Previously pending choice"));
    }

    @Test void newerLocationWinsEvenWhenCoordinatesAreEqualAndOldSuccessOrFailureArrivesLast() {
        var draft = new CustomerProfileDraft(saved());
        var old = draft.beginLocation(true, 31.5, 35.5); var latest = draft.beginLocation(true, 31.5, 35.5);
        assertNotSame(old, latest);
        assertFalse(draft.acceptLocation(old, "Old result")); assertFalse(draft.rejectLocation(old));
        assertTrue(draft.isCurrent(latest)); assertTrue(draft.acceptLocation(latest, "Latest result"));
        assertFalse(draft.acceptLocation(old, "Late old result")); assertFalse(draft.rejectLocation(old));
        assertEquals("Latest result", draft.address()); assertEquals(31.5, draft.toUser().getLatitude());
    }

    @Test void editingAddressInvalidatesPendingResolutionAndPreventsStaleResults() {
        var draft = new CustomerProfileDraft(saved()); draft.setName("Typed"); draft.setPhone("222");
        var old = draft.beginLocation(true, 31.5, 35.5);
        draft.setAddress("Rafidia, Nablus");
        assertFalse(draft.isResolvingLocation()); assertFalse(draft.acceptLocation(old, "Old map result"));
        assertFalse(draft.acceptLocation(old, null)); assertFalse(draft.rejectLocation(old));
        User candidate = draft.toUser();
        assertEquals("Typed", candidate.getFullName()); assertEquals("222", candidate.getPhone());
        assertEquals("Rafidia, Nablus", candidate.getAddress());
        assertEquals(32.2265, candidate.getLatitude()); assertEquals(35.2320, candidate.getLongitude());
    }

    @Test void changedAddressClearsThePinAndDoesNotResurrectUnrelatedSavedCoordinates() {
        var draft = new CustomerProfileDraft(saved());
        var request = draft.beginLocation(true, 31.5, 35.5); draft.acceptLocation(request, "Selected private pin");
        draft.setAddress("Different unknown street");
        assertNull(draft.toUser().getLatitude()); assertNull(draft.toUser().getLongitude());
        draft.setAddress("Saved private pin");
        assertNull(draft.toUser().getLatitude()); assertNull(draft.toUser().getLongitude());
    }

    @Test void cosmeticAddressEditsRetainTheCorrespondingPinButCancelPendingTextReplacement() {
        var draft = new CustomerProfileDraft(saved());
        var request = draft.beginLocation(true, 31.5, 35.5); draft.acceptLocation(request, "Selected private pin");
        draft.setAddress("  SELECTED PRIVATE PIN  ");
        assertEquals(31.5, draft.toUser().getLatitude()); assertEquals(35.5, draft.toUser().getLongitude());
        var later = draft.beginLocation(true, 32.5, 36.5);
        draft.setAddress("Selected Private Pin");
        assertFalse(draft.isResolvingLocation()); assertFalse(draft.acceptLocation(later, "Stale label"));
        assertEquals(31.5, draft.toUser().getLatitude()); assertEquals("Selected Private Pin", draft.toUser().getAddress());
    }

    @Test void recognizedAndExplicitAddressesUseExistingRulesWithoutOldProfileFallback() {
        var draft = new CustomerProfileDraft(saved());
        for (String address : new String[]{"Nablus", "Rafidia, Nablus", "Location (31.5000, 35.5000)"}) {
            draft.setAddress(address); double[] expected = CustomerServices.resolveDestinationCoordinates(null, address);
            assertNotNull(expected); User candidate = draft.toUser();
            assertEquals(expected[0], candidate.getLatitude()); assertEquals(expected[1], candidate.getLongitude());
        }
        draft.setAddress("Unrecognized meaningful address");
        assertNull(draft.toUser().getLatitude()); assertNull(draft.toUser().getLongitude());
    }

    @Test void blankAddressDoesNotReuseSavedAddressOrCoordinates() {
        var draft = new CustomerProfileDraft(saved()); draft.setAddress("   ");
        User candidate = draft.toUser(); assertNull(candidate.getAddress()); assertNull(candidate.getLatitude()); assertNull(candidate.getLongitude());
        User noAddress = saved(); noAddress.setAddress(null);
        User initial = new CustomerProfileDraft(noAddress).toUser();
        assertNull(initial.getAddress()); assertNull(initial.getLatitude()); assertNull(initial.getLongitude());
    }

    @Test void unresolvedSelectionCannotBeSavedAndHasASafeHelpfulMessage() {
        var draft = new CustomerProfileDraft(saved()); var request = draft.beginLocation(true, 31.5, 35.5);
        var failure = assertThrows(IllegalStateException.class, draft::toUser);
        assertEquals("Please wait for the selected location to finish resolving.",
                UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE));
        assertTrue(draft.isCurrent(request)); assertTrue(draft.acceptLocation(request, "Selected pin"));
        assertEquals(31.5, draft.toUser().getLatitude());
    }

    @Test void failedResolutionRetainsFieldsAndPinAndInvalidatesItsLateSuccess() {
        var draft = new CustomerProfileDraft(saved()); draft.setName("Typed"); draft.setPhone("222");
        User before = draft.toUser(); var request = draft.beginLocation(true, 31.5, 35.5);
        assertTrue(draft.rejectLocation(request)); assertProfile(before, draft.toUser());
        assertFalse(draft.acceptLocation(request, "Late success")); assertProfile(before, draft.toUser());
        var invalidLabel = draft.beginLocation(true, 32.0, 36.0);
        assertThrows(IllegalArgumentException.class, () -> draft.acceptLocation(invalidLabel, "  "));
        assertTrue(draft.rejectLocation(invalidLabel)); assertProfile(before, draft.toUser());
    }

    @Test
    void testInvalidSelectedCoordinatesPreserveDraft() {
        var draft = new CustomerProfileDraft(saved()); User before = draft.toUser();

        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 181, -181}) {
            assertThrows(IllegalArgumentException.class, () -> draft.beginLocation(true, bad, 35.0));
            assertThrows(IllegalArgumentException.class, () -> draft.beginLocation(true, 32.0, bad));
            assertProfile(before, draft.toUser());
        }
    }

    @Test
    void testZeroSelectedCoordinatesRemainValid() {
        var draft = new CustomerProfileDraft(saved()); User before = draft.toUser();

        var request = draft.beginLocation(true, 0.0, 0.0); assertTrue(draft.acceptLocation(request, "Zero coordinate pin"));
        assertEquals(0.0, draft.toUser().getLatitude()); assertEquals(0.0, draft.toUser().getLongitude());
    }

    @Test void validationFailureRetainsRawFieldsForCorrectionWithoutChangingSavedUser() {
        User saved = saved(); var draft = new CustomerProfileDraft(saved());
        draft.setName("  "); draft.setPhone(" 222 "); draft.setAddress("1");
        assertThrows(IllegalArgumentException.class, draft::toUser);
        assertEquals("  ", draft.name()); assertEquals(" 222 ", draft.phone()); assertEquals("1", draft.address());
        draft.setName("Corrected"); assertThrows(IllegalArgumentException.class, draft::toUser);
        draft.setAddress("Nablus"); assertEquals("Corrected", draft.toUser().getFullName());
        assertEquals("222", draft.toUser().getPhone()); assertProfile(saved(), saved);
    }

    @Test void successfulMemoryPersistenceUsesOneCompleteDetachedDraftAndDoesNotMutateSessionReference() {
        UserRepository users = UserRepository.createIsolated(); User sessionUser = users.findByUsername("Nbogh");
        String oldName = sessionUser.getFullName(), oldPhone = sessionUser.getPhone(), oldAddress = sessionUser.getAddress();
        Double oldLat = sessionUser.getLatitude(), oldLon = sessionUser.getLongitude();
        var draft = new CustomerProfileDraft(sessionUser); draft.setName("Edited Name"); draft.setPhone("222");
        var request = draft.beginLocation(true, 31.5, 35.5); draft.acceptLocation(request, "Selected private pin");
        User candidate = draft.toUser(); assertNotSame(sessionUser, candidate);
        users.updateUser(candidate);
        User stored = users.findByUsername(sessionUser.getUsername()); assertProfile(candidate, stored);
        assertEquals("Edited Name", stored.getFullName()); assertEquals("222", stored.getPhone());
        assertEquals("Selected private pin", stored.getAddress()); assertEquals(31.5, stored.getLatitude()); assertEquals(35.5, stored.getLongitude());
        assertEquals(oldName, sessionUser.getFullName()); assertEquals(oldPhone, sessionUser.getPhone());
        assertEquals(oldAddress, sessionUser.getAddress()); assertEquals(oldLat, sessionUser.getLatitude()); assertEquals(oldLon, sessionUser.getLongitude());
    }

    @Test void mockedJdbcFailureRetainsCompleteDraftAndSavedSessionAndCacheForRetry() throws Exception {
        UserRepository users = UserRepository.createIsolated();
        User savedUser = saved();
        users.addUser(savedUser);
        User sessionUser = users.findByUsername(savedUser.getUsername());
        User before = new CustomerProfileDraft(sessionUser).toUser();
        var draft = new CustomerProfileDraft(sessionUser); draft.setName("Edited Name"); draft.setPhone("222");
        var request = draft.beginLocation(true, 31.5, 35.5); draft.acceptLocation(request, "Selected private pin");
        User candidate = draft.toUser();
        Connection conn = mock(Connection.class); PreparedStatement write = mock(PreparedStatement.class);
        when(conn.prepareStatement(anyString())).thenReturn(write);
        SQLException sql = new SQLException("Simulated database failure"); when(write.executeUpdate()).thenThrow(sql);
        DatabaseConnection.setConnectionSupplier(() -> conn);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> users.updateUser(candidate));
        assertSame(sql, failure.getCause()); verify(write).setString(1, "Edited Name"); verify(write).setString(2, "222");
        verify(write).setString(3, "Selected private pin"); verify(write).setDouble(4, 31.5); verify(write).setDouble(5, 35.5);
        assertEquals("Could not save your changes because the data service is temporarily unavailable. Please try again.",
                UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE));
        assertProfile(candidate, draft.toUser()); assertProfile(before, sessionUser);
        DatabaseConnection.resetConnectionState();
        assertNotSame(sessionUser, users.findByUsername(sessionUser.getUsername()));
        assertProfile(before, users.findByUsername(sessionUser.getUsername()));
        users.updateUser(draft.toUser()); assertProfile(candidate, users.findByUsername(sessionUser.getUsername()));
        assertProfile(before, sessionUser);
    }

    @Test
    void testAssigningIdenticalAddressKeepsPendingMapRequest() {
        var draft = new CustomerProfileDraft(saved());
        var pending = draft.beginLocation(true, 32.0, 35.0);

        draft.setAddress(draft.address());

        assertTrue(draft.isCurrent(pending));
        assertTrue(draft.acceptLocation(pending, "Selected street"));
        assertEquals("Selected street", draft.toUser().getAddress());
    }

    @Test
    void testMissingLongitudeLeavesPreviousMapRequestCurrent() {
        var draft = new CustomerProfileDraft(saved());
        var pending = draft.beginLocation(true, 32.0, 35.0);

        assertNull(draft.beginLocation(true, 31.0, null));

        assertTrue(draft.isCurrent(pending));
        assertTrue(draft.acceptLocation(pending, "Selected street"));
        assertEquals(35.0, draft.toUser().getLongitude());
    }

    @Test
    void testNullCallbackTokenCannotReplaceOrRejectPendingSelection() {
        var draft = new CustomerProfileDraft(saved());
        var pending = draft.beginLocation(true, 32.0, 35.0);

        assertFalse(draft.acceptLocation(null, "Unrelated street"));
        assertFalse(draft.rejectLocation(null));

        assertTrue(draft.isCurrent(pending));
    }

    @Test
    void testMissingGeocodedAddressLeavesRequestAvailableForRecovery() {
        var draft = new CustomerProfileDraft(saved());
        var pending = draft.beginLocation(true, 32.0, 35.0);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> draft.acceptLocation(pending, null));

        assertEquals("Invalid delivery address.", failure.getMessage());
        assertTrue(draft.isCurrent(pending));
        assertTrue(draft.acceptLocation(pending, "Recovered street"));
        assertEquals(32.0, draft.toUser().getLatitude());
    }

    @Test
    void testExistingRecognizedAddressWithoutCoordinatesResolvesOnSave() {
        User user = saved();
        user.setAddress("Nablus");
        user.setLatitude(null);
        user.setLongitude(null);
        var draft = new CustomerProfileDraft(user);

        User candidate = draft.toUser();

        assertEquals(32.2250, candidate.getLatitude());
        assertEquals(35.2600, candidate.getLongitude());
        assertNull(user.getLatitude());
        assertNull(user.getLongitude());
    }

    @Test
    void testLegacyProfileWithOneCoordinateRejectsSaveUntilCorrected() {
        User user = saved();
        user.setLatitude(null);
        var draft = new CustomerProfileDraft(user);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, draft::toUser);

        assertEquals("Latitude and longitude must both be provided or both be null.", failure.getMessage());
        assertEquals(user.getAddress(), draft.address());
        draft.setAddress("Nablus");
        assertEquals(32.2250, draft.toUser().getLatitude());
    }

    @Test
    void testBlankAddressEditsCanBeFollowedByRecognizedReplacement() {
        User user = saved();
        user.setAddress(null);
        var draft = new CustomerProfileDraft(user);

        draft.setAddress(" ");
        assertNull(draft.toUser().getAddress());
        draft.setAddress("Nablus");

        User candidate = draft.toUser();
        assertEquals("Nablus", candidate.getAddress());
        assertEquals(32.2250, candidate.getLatitude());
        assertEquals(35.2600, candidate.getLongitude());
    }
}
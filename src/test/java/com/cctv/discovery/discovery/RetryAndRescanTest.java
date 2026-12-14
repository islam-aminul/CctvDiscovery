package com.cctv.discovery.discovery;

import com.cctv.discovery.config.AppConfig;
import com.cctv.discovery.model.Credential;
import com.cctv.discovery.model.Device;
import com.cctv.discovery.model.Finding;
import com.cctv.discovery.model.RTSPStream;
import com.cctv.discovery.service.OnvifService;
import com.cctv.discovery.service.RtspPathCache;
import com.cctv.discovery.service.RtspService;
import com.cctv.discovery.testing.FakeRtspServer;
import com.cctv.discovery.util.TargetParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Using the scanner a second time: after Stop, and on a single device.
 *
 * <p>Both were broken in 2.0.0. Stop set a flag in the port scanner and the
 * stream analyser that nothing cleared, so every later scan in that session
 * came back empty or unmeasured. A retry with other credentials left the
 * earlier "Could not sign in" in the report and never measured the streams it
 * found.
 */
class RetryAndRescanTest {

    private static final String STREAM = "/Streaming/Channels/101";

    @TempDir
    Path tmp;

    private FakeRtspServer server;
    private ScanCoordinator scanner;

    private static class Recorder implements ScanCoordinator.Listener {
        final AtomicReference<List<Device>> list = new AtomicReference<>(List.of());
        @Override public void onProgress(double fraction, String message) { }
        @Override public void onDevicesFound(List<Device> devices) { }
        @Override public void onDeviceList(List<Device> devices) { list.set(devices); }
        @Override public void onDeviceChanged(Device device) { }
        @Override public void onFinished(long seconds, boolean cancelled) { }
    }

    @BeforeEach
    void setUp() throws Exception {
        server = new FakeRtspServer(FakeRtspServer.Style.CAMERA, "admin", "right", Set.of(STREAM));
        AppConfig config = AppConfig.forTesting(tmp.resolve("user-settings.properties"));
        config.setProperty("discovery.wsdiscovery.enabled", "false");
        config.setProperty("mac.resolution.enabled", "false");
        // The loopback computer's own services are not what is being tested.
        config.setProperty("discovery.http.ports", "1");
        config.setProperty("discovery.other.ports", "1");
        config.setProperty("discovery.rtsp.ports", String.valueOf(server.port()));
        config.setProperty("timeout.stream.analysis", "3000");
        config.setProperty("stream.analysis.duration", "1");

        RtspService.RtspDiscoveryConfig sdpOnly = new RtspService.RtspDiscoveryConfig();
        sdpOnly.setValidationMethod(RtspService.RtspValidationMethod.SDP_ONLY);
        RtspService rtsp = new RtspService(sdpOnly, new RtspPathCache(tmp.resolve("paths.properties")));
        scanner = new ScanCoordinator(new NetworkScanner(), new OnvifService(), rtsp, new StreamAnalyzer(), config);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.close();
        scanner.shutdown();
    }

    /** The fake server sends no pictures, so measuring it always ends in an error; none means it was skipped. */
    private static boolean measured(RTSPStream stream) {
        return stream.isAnalyzed() || stream.getAnalysisError() != null;
    }

    @Test
    @DisplayName("Scanning again after Stop finds and measures as if nothing had been stopped")
    void scanAfterStop() {
        scanner.cancel();

        Recorder seen = new Recorder();
        scanner.run(TargetParser.parse("127.0.0.1"), List.of(new Credential("admin", "right")), seen);

        assertEquals(1, seen.list.get().size(), "the address scan was still stopped");
        Device device = seen.list.get().getFirst();
        assertEquals(Device.DeviceStatus.COMPLETED, device.getStatus());
        assertTrue(device.getRtspStreams().stream().allMatch(RetryAndRescanTest::measured),
                "the streams were found but never measured");
    }

    private Device scannedWith(String password) {
        Recorder seen = new Recorder();
        scanner.run(TargetParser.parse("127.0.0.1"), List.of(new Credential("admin", password)), seen);
        return seen.list.get().getFirst();
    }

    private static boolean hasFinding(Device device, String title) {
        return device.getFindings().stream().anyMatch(f -> f.title().equals(title));
    }

    @Test
    @DisplayName("A retry that signs in leaves nothing behind from the failure, and measures the streams")
    void successfulRetry() {
        Device device = scannedWith("wrong");
        assertTrue(hasFinding(device, "Could not sign in"), "the test needs a failure to recover from");

        assertTrue(scanner.retry(device, List.of(new Credential("admin", "right"),
                new Credential("admin", "wrong")), new Recorder()));

        assertEquals(Device.DeviceStatus.COMPLETED, device.getStatus());
        assertFalse(hasFinding(device, "Could not sign in"));
        assertFalse(device.isAuthFailed());
        assertNull(device.getErrorMessage());
        assertEquals("right", device.getPassword());
        assertFalse(device.getRtspStreams().isEmpty());
        assertTrue(device.getRtspStreams().stream().allMatch(RetryAndRescanTest::measured));
        assertEquals(1, server.rejectedLogins(), "the refused password was not needed again");
    }

    @Test
    @DisplayName("A retry that is refused too says so once")
    void refusedRetry() {
        Device device = scannedWith("wrong");

        assertTrue(scanner.retry(device, List.of(new Credential("admin", "also wrong")), new Recorder()));

        assertTrue(device.isAuthFailed());
        assertEquals("Sign-in needed", device.statusLabel());
        assertEquals(1, device.getFindings().size(), device.getFindings().toString());
        assertTrue(hasFinding(device, "Could not sign in"));
    }

    @Test
    @DisplayName("Retrying works after the scan was stopped")
    void retryAfterStop() {
        Device device = scannedWith("wrong");
        scanner.cancel();

        scanner.retry(device, List.of(new Credential("admin", "right")), new Recorder());

        assertEquals(Device.DeviceStatus.COMPLETED, device.getStatus());
        assertTrue(device.getRtspStreams().stream().allMatch(RetryAndRescanTest::measured));
    }

    @Test
    @DisplayName("That ONVIF answers anyone stays in the report after a password is tried")
    void openDetailsSurviveRetry() {
        Device device = scannedWith("wrong");
        device.addFinding(new Finding(Finding.Severity.MEDIUM, "Security",
                "Device details readable without a password", "detail", "recommendation"));

        scanner.retry(device, List.of(new Credential("admin", "right")), new Recorder());

        assertTrue(hasFinding(device, "Device details readable without a password"));
    }

    /** What ScanReader makes of a saved device: every port is there, none says what it speaks. */
    private static Device fromSavedScan(int port) {
        Device device = new Device("127.0.0.1");
        device.setManufacturer("Hikvision");
        device.setType(Device.DeviceType.CAMERA);
        device.setStatus(Device.DeviceStatus.AUTH_FAILED);
        device.getOpenSpecialPorts().add(port);
        device.addFinding(new Finding(Finding.Severity.INFO, "Access", "Could not sign in", "detail", "advice"));
        return device;
    }

    @Test
    @DisplayName("A device from a saved scan can be retried")
    void retryFromSavedScan() {
        Device device = fromSavedScan(server.port());

        assertTrue(scanner.retry(device, List.of(new Credential("admin", "right")), new Recorder()));

        assertEquals(Device.DeviceStatus.COMPLETED, device.getStatus());
        assertEquals(List.of(server.port()), device.getAllOpenPorts());
        assertFalse(hasFinding(device, "Could not sign in"));
    }

    @Test
    @DisplayName("A saved device that no longer answers keeps its earlier results")
    void savedDeviceGone() throws Exception {
        Device device = fromSavedScan(server.port());
        server.close();

        assertFalse(scanner.retry(device, List.of(new Credential("admin", "right")), new Recorder()));

        assertEquals(Device.DeviceStatus.AUTH_FAILED, device.getStatus());
        assertTrue(hasFinding(device, "Could not sign in"));
    }

    @Test
    @DisplayName("Stopping a retry draws no conclusion about the password")
    void stoppedRetry() {
        Device device = scannedWith("wrong");

        scanner.retry(device, List.of(new Credential("admin", "right")), new Recorder() {
            @Override public void onDeviceChanged(Device changed) {
                scanner.cancel();
            }
        });

        assertEquals(Device.DeviceStatus.CANCELLED, device.getStatus());
        assertTrue(device.getFindings().isEmpty(), device.getFindings().toString());
    }
}

# Backlog

What is still open after the Java 25 overhaul, and what was closed along the
way. This replaces the point-in-time `PROJECT_REVIEW.md` that lived on the
`claude/project-review-n2sMq` branch, checked against the current code on
2026-10-10.

## Open

### Protocol coverage

- **Recorder support verified on one site only.** On 2026-10-09 the full scan
  of a Hikvision NVR and six cameras (192.168.1.200 to .206) completed in
  214 s: the NVR was recognised with ONVIF off, all six channels were walked,
  its undecodable main streams were reported rather than dropped, and the
  cameras were not mistaken for recorders. Dahua, Uniview and the other
  recorder patterns have still only run against the fake server.
- **ONVIF tested on one camera.** On 2026-10-10 a CP Plus Wi-Fi camera
  (192.168.0.113, ONVIF on 8000, RTSP on 5543) was scanned with no password,
  a wrong one, the right one, a wrong one before the right one, a range that
  excluded it, and announcement listening off. All gave the expected result.
  It serves video to anyone while ONVIF wants a password; a camera whose ONVIF
  answers anyone has only met the fake device service.
- **Excel's library logs to nowhere.** POI logs through Log4j, which finds no
  provider and prints an error line to the console on every export. Adding
  `log4j-to-slf4j` would route it into the application log.
- **That recorder's relayed video does not decode, in this tool or ffprobe.**
  Every channel describes itself as H.264 (fmtp says Main level 2.0, the SPS
  says level 4.2) and decodes at 44x32 with errors, while the cameras' own
  streams decode cleanly. Probably a device setting (H.265 or a "smart" codec
  relayed under an H.264 label); worth raising with the site, since most
  viewing software will not play it.
- **No IPv6.** `NetworkUtils` and `TargetParser` are IPv4 only. Cameras on
  IPv6-only segments cannot be scanned.
- **Vendor SDK protocols are still not spoken.** 37777 (Dahua) and 34567
  (Xiongmai) now identify the family and raise a finding, but the protocols
  themselves are proprietary and are not implemented, so a device that offers
  video only over its maker's protocol is still reported without streams.
  Implementing either means reverse-engineering a binary protocol; weigh that
  against telling the operator to turn ONVIF on.

### Product

- **Credentials are per-session.** They are entered again for every run. Stored
  profiles per site would need encryption at rest; decide where the key lives
  before building it.
- **A scan cannot be resumed.** Closing the window mid-scan loses progress.
  Everything found so far is kept if Stop is used instead.

### Engineering

- **`MainController` is still the largest class, at about 1,350 lines.** The
  scan, network selection, export and help were split out on 2026-09-24
  (`ScanCoordinator`, `NetworkSelection`, `ReportExchange`, `HelpDialog`); what
  remains is window layout, the results tables and the credential dialog.
  Splitting further is optional.
- **Protocol behaviour still needs hardware to verify.** The measurement maths
  is now pinned by a fixture, but DESCRIBE, SETUP and interleaved RTP are still
  only exercised against the one camera on the bench. A recorded RTSP server
  would let those be asserted in CI too.

## Decided

- **Every password is tried on every device, wrong ones included.** Finding the
  password that works matters more than avoiding failed logins. What was cut
  is repetition, not attempts: RTSP path probing stops at the first refusal, so
  a wrong password costs one RTSP failure per device instead of one per path.
  With ONVIF enabled it is also tried once per service address, so a wrong
  password can cost two or three failures per device. Hikvision keeps a
  separate ONVIF user list, so it may not share the lockout counter; unverified.

## Closed by the overhaul

Kept here so the same ground is not re-reviewed.

| Item | Where it stands |
|---|---|
| No unit tests | 195 tests |
| Excel password derived from a fixed code in the source | The code is gone; each report is protected with its own random password that is never shown |
| Report claimed protection it did not have | Sheets and workbook structure are locked; checked in Excel 16 on 2026-10-10: edits, new sheets, renames and unprotecting are refused, while selecting, copying and filtering work. Not encrypted: anyone with the file can read it, stream passwords included |
| JVM-wide TLS verification disabled | Scoped to the ONVIF client only |
| XML external entities accepted from the network | DOCTYPE and entities refused in `XmlUtils` |
| MAC invented from the ONVIF endpoint UUID | Never derived from the UUID; ARP, then ONVIF |
| 126-entry vendor list | 54,023 IEEE assignments, refreshed by `scripts/Update-OuiData.ps1` |
| Ports classified by number | Confirmed by protocol, so non-standard ports are found |
| Port 8000 open meant "recorder" | Channel count, ONVIF scope or model name |
| Media requests sent to the device service | Sent to the media service from `GetCapabilities` |
| Frame capture failed on cameras with audio | Asks for an image rather than the next frame |
| `stimeout` ignored by FFmpeg 6 | Uses `timeout`; a silent host is dropped in about 3s |
| Bitrate off by four orders of magnitude | Packet sizes over the presentation-timestamp span |
| Profile never reported | Read from the codec context and the SDP |
| Sub-stream rules keyed on the stream name | Keyed on measured resolution |
| Credentials required before scanning | Optional |
| Devices identified one at a time | Parallel, bounded by `threads.devices.parallel` |
| A modal interrupted a running scan | Removed |
| Settings and logs written beside the executable | Per-user directories |
| Passwords visible while typing | Masked in both credential dialogs |
| `/8` accepted and stalled; `/31` and `/32` scanned nothing | Merged intervals, lazy iteration, RFC 3021 |
| Interface mode assumed /24 | Uses the adapter's real prefix |
| Keystore password printed in the build log | Signing only with a supplied keystore |
| Java 8 with a build that failed on JDK 8 | Java 25 with a jlink runtime |
| Stream timing never tested | A committed clip pins bitrate, frame rate and GOP; the old bug now fails 4 tests |
| Path cache lost between runs | Remembered per vendor in the user data directory |
| Three build platforms | Five: adds macOS x64 and Linux ARM64 |
| Ingenic/Happytime OEM path not probed | `/live/channel0` added, verified on the bench camera |
| ONVIF Media2 never called | Found via GetServices, used when Media1 returns nothing |
| Vendor SDK ports ignored | Identify the family, and raise a finding when nothing else answers |
| Excel the only export | CSV and JSON as well |
| No dark theme | Light, dark, or follow the system |
| Ad-hoc colours scattered through the code | One tri-tone palette in tokens; no hex values left in Java |
| Contrast claimed, never measured | `PaletteContrastTest` reads the tokens and asserts every pairing |
| A saved scan could not be reopened | JSON loads back, with its streams and findings |
| ONVIF results ignored the chosen range | Kept only when inside the targets; only adapters on the targets are probed |
| Prama cameras unrecognised | Identified by OUI and mapped to the Hikvision firmware family |
| A recorder with ONVIF off was taken for a camera | Recognised by a second channel and its ISAPI model; verified on a DS-7W08NI-Q1 |
| A wrong password was tried on every RTSP path | Probing stops at the first refusal |
| An undecodable stream hung the scan for over an hour | FFmpeg calls run under a deadline |
| The export asked for a password and whether to include credentials | Asks only for the location code; stream addresses always carry the working credentials |
| The first port-scan pass missed hosts while the address cache was cold | Each target on a local subnet is sent one datagram, then a 0.4 s pause. With the cache cleared, the first pass on the test site missed 5, 3 and 3 of 7 hosts before and 0 of 7 after, three trials each |
| ONVIF never asked when no credentials were entered | Asked once without a password, as RTSP paths already were; an ONVIF service that answers anyone is a finding |
| A refused ONVIF password went unmentioned when video was still found | A finding says ONVIF refused it, or needs one, so blank model and firmware are explained |
| JSON gave a site's router the status `AUTH_FAILED` | Carries `statusLabel` ("Not a camera") beside the status a reopened scan reads |
| The credential list showed each password in full | Masked to its first and last characters |
| The network dialog preselected a Hyper-V switch over the Wi-Fi | Real adapters are listed before virtual ones |
| A company name in the window header | No organisation or owner is named anywhere in the interface |
| The SFX described itself as Microsoft's Internet Explorer | Carries the launcher's version information; publisher and company read "CCTV Discovery" |
| Help screenshots from v1.1.4, with another product's branding | Retaken from the current window; the manual rewritten to match |
| Dependency licences stripped from the package | LICENSE, NOTICE, THIRD-PARTY-NOTICES.txt and a licenses folder ship with it |
| A sub-stream outside the limits showed only on the Streams sheet | Also a finding, one per device, naming every sub-stream at fault. An earlier entry here said the limits were never checked; they were, but nothing pointed to the result |
| Long stream addresses were cut off, in sheets locked against widening | Columns fit their text, and widths can be changed while the contents stay locked |
| After Stop, every later scan found no devices until the program was restarted | Fixed in 2.0.1: the port scanner and the stream analyser kept the stop request. 2.0.0 is affected |
| "Try other credentials..." left "Could not sign in" in the report and never measured the streams it found | Runs as a one-device scan with progress and Stop: earlier findings are replaced and streams measured. Checked against a password-protected H.264 server and the CP Plus camera |
| "Try other credentials..." refused a password already in the list, even for a device it had never been tried on | Sent anyway, and before the others |
| A device from a saved scan could not be retried: its ports had lost their meaning | Its ports are checked again first; if it does not answer, its saved results stay |
| A device being identified when Stop was pressed was blamed on an unknown stream path | Shown as "Cancelled", with no finding |
| A device on its maker's own port only was labelled "Not a camera" | Labelled "No video", with a note naming the protocol |
| A camera that refused the password was also said to offer no ONVIF or RTSP | That finding is raised only when neither answered |

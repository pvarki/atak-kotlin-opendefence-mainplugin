# ATAK and TPP notes

Behaviour of ATAK and of TAK.gov's Third-Party Pipeline (TPP) that OpenDefence plugins have had to work around. Each
item says what happens and what to do. Observed on ATAK-CIV 5.6, 5.7 and 5.8, unless the item names a build.

## TPP

- **The mirror rewrites some POMs.** TPP resolves dependencies through TAK's own mirror, which strips a POM's top-level
  `<repositories>` section. A section that sits only inside `<profiles>` stays. Such a POM's sha256 cannot match Maven
  Central's, and with strict dependency verification the build stops at the first task that resolves it ("Dependency
  verification failed … from repository takArtifactoryVirtual"). Jars are not rewritten.
  - Trust each such POM alone, by exact coordinates and file, under `<trusted-artifacts>` in
    `gradle/verification-metadata.xml`, and keep every jar pinned:
    `<trust group="…" name="…" version="…" file="<name>-<version>.pom" reason="TPP mirror strips its repositories"/>`.
    A POM runs no code, and any dependency it adds or changes still needs its own verified entry. A trusted POM is not
    verified locally either.
  - Before each submission, after a build that resolves every configuration, run `tpp-check`
    (python-tpp-preflight) on the checkout. It prints the trust lines still missing. Without it, each missing
    line costs a TPP round.
  - If a pre-commit hook keeps verification strict, let it accept exactly that form and nothing wider.
  - Once TAK's sha256 for such a POM is known, add it as an `also-trust` under the POM's own entry and remove the trust
    line.
- **The result package lacks the details.** It holds `build.log`, the Fortify results (`fortify_scan.txt`,
  `scan_results.fpr`, a PDF), `dependency-check-report.html` and an `sbom` folder, which is empty on a failed build. The
  log names the artifacts that failed verification, but not their checksums, and the verification report it points to
  is not in the package.
- **artifacts.tak.gov is for US government personnel only.** Its files cannot be fetched from outside, so a
  mirror-rewritten file's checksum can come only from someone with access or from TAK.gov support.
- **TPP takes the newest patch release of the line.** It builds against the newest SDK patch release on its own
  repository, which can be newer than the SDK that TAK.gov offers for download (for example 5.8.0.9 while the download
  was still 5.8.0.8). Trust the line's patch releases by pattern, not one exact version.
- **Fortify runs even when the build fails.** It analyses the sources on its own. OWASP dependency-check scans only
  what the build resolved, so a failed build shows the wrapper and TAK's lint tool but not the plugin's own
  dependencies. It matches CVE-2025-54057 (Apache SkyWalking) to TAK's `takdevlint.aar` with low confidence: a false
  positive, and not in the APK.
- **The APK is signed despite its name.** `app-civ-release-unsigned.apk` in the result carries TPP's signature ("TAK
  Product Center ATAK Untrusted Plugin Release"). Check it with `apksigner verify --print-certs`.
- **One build per line.** TPP builds the line that `atakVersion` in `gradle.properties` names and names the APK after
  the zip's single root folder. Make one zip per line, changing only `atakVersion`.

## ATAK

- **Dialog texts from a plugin's resources show as numbers.** ATAK's `Pan*Preference` classes read
  `android:dialogMessage` and `android:dialogTitle` as plain text, so `@string/…` there shows as a number such as
  `@2130903145`. Titles and summaries resolve. Set dialog texts in code.
- **Dialogs need the settings page's own window.** A dialog built on the MapView's context opens behind ATAK's settings
  and looks like a tap that does nothing. Use the preference fragment's activity.
- **A nested `PreferenceScreen` crashes.** It opens a dialog that a plugin's context cannot show (BadTokenException).
  Open sub-pages through ATAK's `showScreen` instead.
- **A plugin's `values-fi` never shows through ATAK's plugin context.** ATAK builds the plugin's context with ATAK's
  configuration, and ATAK 5.8 keeps its app language at en-US ahead of the phone's (`[en_US, fi_FI]` on a Finnish
  phone), which picks the default resources. From Android 13 that app language also overrides
  `Resources.getSystem()` in ATAK's process, and `Locale.getDefault()` there is en_US; only `LocaleManager`'s system
  locales give the phone's. Wrap the plugin's context in one that swaps only the locale (`PhoneLanguage`), keep ATAK's
  plugin context underneath for its class loader, and keep every language in the App Bundle. Code in the plugin's own
  process already follows the phone.
- **Clear Content ends with ATAK quitting.** ATAK calls each `ClearContentRegistry` listener, clears its own data, then
  calls `System.exit(0)`. Finish the plugin's wipe synchronously in the listener, and stop work still running (a
  download, a background job) first. No later callback comes.
- **A .pref import with unchanged values notifies no one.** `SharedPreferences` listeners hear only keys whose value
  changes, and ATAK's `com.atakmap.app.PREFERENCES_LOADED` broadcast carries no extras. A plugin cannot tell which
  file or keys an import brought.
- **An open settings page does not refresh itself.** A change made elsewhere (Clear Content, an import, the plugin's
  own code) leaves the page's fields and check boxes as they were drawn. Re-read them in a preference listener.
- **`SharedPreferences` keeps listeners weakly.** Hold the listener in a field, or it stops being called.
- **Stopping ATAK while it loads plugins disables them.** A force stop (for example `adb shell am force-stop`) during
  plugin loading leaves `shouldLoad-<package>=false`, and the plugin stays off until it is ticked again in ATAK's
  Plugins. Install over adb, but restart ATAK by hand.
- **ATAK's class loader is parent-first.** `kotlin/` and the other packages ATAK ships come from ATAK's copies in
  ATAK's process, whatever the APK bundles. Code in ATAK's process must not need a newer library than the oldest
  supported line ships; declare those libraries compileOnly.
- **Signers differ by build.** Developer (SDK) ATAK is signed with the public SDK development key, and Play and TAK.gov
  ATAK with the production key. A plugin service that checks its caller's signer needs the right pin per build type, and
  debug builds load only in developer ATAK. A refusal crosses the binder as `SecurityException`, which the calling side
  must catch, or ATAK crashes. TAK.gov's ATAK-CIV 5.6.0.24, 5.7.0.17 and 5.8.0.10 (2026-11-19) and 5.7.0.18, 5.8.0.12
  and 5.9.0.4 (2026-12-13), civSmall release, each carry one signer, `O=ATAK Development Group`, SHA-256
  `94cf4bac08acfd8a90ddfce88f5772215ae0639833d5dd8bfe3fd6819c8961da`, the same key as Play's 5.6.0.12, with no rotation
  lineage (`apksigner verify --print-certs` and `apksigner lineage`); 5.9.0.4 is signed with v2 and v3 only, without
  v1. Pin that digest for release builds, never the SDK development key.
- **TPP's APKs do not load in developer ATAK.** They carry TPP's signature, which developer ATAK does not accept, so
  test a release APK on Play or TAK.gov ATAK, and a debug APK on developer ATAK. Other TAK.gov-signed plugins, such as
  Data Sync, do not load there either: test what needs one (sending a mission to a Data Sync feed) with TAK.gov-signed
  builds on Play or TAK.gov ATAK. Android refuses to update a plugin to an APK with another signer, so going between a
  TAK.gov-signed and a debug build on one phone needs an uninstall, which deletes the plugin's data.
- **A plugin's own process changes the checks.** A component that runs in its own process (`android:process`) is
  outside ATAK's process: it may bundle libraries that ATAK's process must not, so an APK check for "no `kotlin`
  package" does not hold as such. Scan and lock what ATAK's process can reach from `plugin.xml` separately from that
  process.
- **A symbol code needs its table's own version digits.** From ATAK 5.6.0.24 on,
  `MilStd2525dSymbolTableBase.getSymbol` takes only a code whose first two digits equal the table's version, so
  `SymbologyProvider.getProviderFromSymbol` is null for any other, and ATAK draws such a mark's plain CoT icon ("could
  not render"). 5.6.0.18 and Play's 5.6.0.23 also took `10` on the 2525D table. ATAK registers 2525D `11` and 2525E
  `13`; 5.8 adds APP-6D `10` and 2525E ch.1 `15`. ODMain keeps `10` and gives ATAK `11` on every line
  (`ATAK_TABLE_VERSION` in `:core`), so one wire form draws on 5.6.0.24 and later and on 5.8, and it reads `10` and
  `11` alike. 5.8 draws `11` through its 2525D provider, because that table's strict version check takes it
  (`MilStd2525dSymbolTableBase.getSymbol`), not because of the order the providers are registered in: the art matches
  APP-6D's for every symbol ODMain has built in, and only ATAK's own details name the standard "2525D". Go back to `10`
  only when no ATAK build in use lacks an APP-6D provider (5.6.0.24 to 5.6.0.26 and 5.7.0.17 phones would go
  plain). Another client's `10` mark still loses its symbol on 5.6.0.24 and later. A mark placed before the build
  that writes `11` keeps `10` in ATAK's archive, and stays a plain CoT icon on 5.6.0.24 and later (logcat:
  `could not render: 10…`) until ODMain writes it again, by placing it again or editing it.
- **`Contacts.getAllIndividualContactUuids` can skip a Data Sync feed.** It goes through a private filter that leaves
  out a contact whose update status is null or `NA`, or whose extras have `fakeGroup` set. The filter is the same in
  the classes of main.jar 5.6.0.26, 5.7.0.17, 5.8.0.10 and 5.9.0.3. On developer ATAK 5.9.0.3 with Data Sync 6.2.3
  (debug build), a subscribed feed showed in ATAK's contact list, but this call did not return it. Read
  `Contacts.getAllContacts()`, which is public, unfiltered and the same on all four, and keep the `IndividualContact`
  entries. ODMain does this (`DataSyncFeeds`).
- **Data Sync drops a send made while no TAK server is connected.** A SEND_TO_MISSION then brings up ATAK's own
  "Configure TAK Server" dialog ("Not connected to server, check network settings?"), and the item did not reach the
  feed after the connection came back (developer ATAK 5.9.0.3, Data Sync 6.2.3, 2026-12-19). Check that a TAK server
  is connected at the feed's host, or any server when the feed's contact uid shows no host
  (`DataSyncFeeds.serverUp`), before handing an item to Data Sync, and hand it over once one is. ODMain does this for
  answers and requests (`Fires`) and for my marks and their edits (`Sends`).
- **Data Sync 6.2.3 ignores `silentDataSyncPublish`.** A persist of a point in a feed sent nothing. A persist of a
  shape raised Data Sync's "Publish Content to Feeds" prompt (developer ATAK 5.9.0.3, 2026-12-20). A
  SEND_TO_MISSION with `quiet` updates an item already in the feed. ODMain keeps an edit with ATAK's internal
  dispatch of the item's own CoT event, then sends it with a quiet SEND_TO_MISSION (`MarkEdit`, `Sends.update`).
- **Data Sync keeps a feed's contact after this device left it, and TAK keeps its subscription.** Data Sync 6.2.3's
  Unsubscribe (`DELETE …/subscription`, 200) omits `disconnectOnly=false`, so TAK keeps the stored row and
  `GET /api/missions/guid/{guid}/subscriptions` still lists the phone: only a `false` answer can be trusted. ODMain
  treats a feed as possibly left after a send that got no change notice within 30 s while connected, until a notice from
  the feed comes (`FeedReach`).
- **A send to a feed this device left goes nowhere.** It logs `checkConnected not subscribed`, and Data Sync toasts
  "Must first join <feed>". Nothing goes, and no change notice comes (developer ATAK 5.9.0.3, Data Sync 6.2.3,
  2026-12-30). ODMain checks its request and answer carriers the same way (`CarrierChecks`).
- **Upright, an ATAK pane shrinks the map to the pane's top edge.** `SidePane` resizes `main_map_container`, and the
  map host inside it, while `map_parent`, which holds it, keeps its height. A view a plugin pins to the map's bottom
  edge rides up to the middle of the screen. A map host whose bottom edge ends above `map_parent`'s tells that a pane
  sits under it. The pane's handle, `sidepanehandle_background_portrait`, 80 dp wide and centred on the map host's
  bottom edge, stays while the pane is pulled down, with the map at full height again, and goes when the pane closes,
  without a size change. Both ids are in main.jar 5.6.0.26, 5.7.0.17, 5.8.0.10 and 5.9.0.3. ODMain lays its thumb bar
  out as one row beside the handle then (`MapDock`, `BarLayout`).

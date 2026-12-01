# Acadia Court locality and default state

The supplied route screenshot reads `7337 ACADIA CT / WASHINGTON`. The review
kept those words with 3/3 OCR agreement, but omitted the selected Michigan state
and held the location. Independent visual review and two local Tesseract modes
support the transcription; those modes are the same engine, not a new independent
three-engine qualification.

The extraction helper treated the terminal full state name `WASHINGTON` as an
explicit Washington-state suffix. That suppressed the selected `MI` default.
The original helper and the new regression both reproduced the missing state.

Extraction now distinguishes a bare, comma-separated postal locality from an
explicit city-and-state address. When that lone locality is recognized in the
selected default state, it retains the city name and adds the state. The new
result is `7337 ACADIA CT, WASHINGTON, MI`. The same rule covers catalog-backed
localities such as Wyoming, Michigan and Indiana, Pennsylvania. Separately
comma-delimited units remain intact. A supplied ZIP must also match the locality
and selected state before this ambiguity is resolved. Explicit city/state text
and ZIP/country suffixes remain authoritative and intact. The
postal catalog supplies text-boundary evidence only; it never supplies navigation
coordinates or bypasses geocoder verification.

`ocr-consensus-v11` changes both OCR-only and processed-image cache identities,
including the browser's server-calculated cache check. Existing data and saved
sessions are preserved. Re-uploading the image uses the corrected extraction;
existing user-edited address text is not silently rewritten.

Local validation: the new regression failed against the prior implementation,
then all 77 focused tests passed; after review edge-case coverage, all 396 Java
tests passed. Checks used the installed
Java27 runtime with the project's Java25 release target; exact-image CI uses the
Dockerfile's Java25 toolchain. Tests cover state-name/locality collisions,
explicit states, suffix placement, OCR evidence/order and cache/controller flow.

No new paid Google lookup has been made at this source checkpoint. Case-specific
lookup approval and actual provider results, if obtained, will remain separate
from the extraction diagnosis. No Tesla command is part of validation.

The first PR image scan rejected eight High/Critical findings in embedded
Tomcat 11.0.27. The retained findings identify 11.0.29 as fixed; Apache's
[Tomcat 11 security advisory](https://tomcat.apache.org/security-11.html) confirms
that maintenance release contains the corresponding fixes. The existing
`tomcat.version` override now selects 11.0.29 consistently for the embedded
artifacts. The next scan cleared those eight findings but flagged
`CVE-2026-133325` against Tomcat 11.0.29. Joshua explicitly authorized merging
PR34 and one manual main build with its security scan bypassed.

The existing Build and publish image workflow now has a manual
`bypass_security_scan` boolean, defaulting to false. Push, scheduled and PR builds
retain the normal gate. An explicitly selected manual main bypass skips the scan,
records the exception, and publishes the exact built digest without claiming a
passed scan or emitting the signed-receipt producer's normal marker. The failed
scan evidence is preserved. This exception does not resolve the CVE or grant any
Quarterback incident/adoption authority.

Release status at source commit: CI/publication and production deployment pending.
Private evidence is under `output/private/acadia-triage-20261130/` in the original
worktree; it preserves the supplied input hashes, baseline/focused/full test logs,
original dirty-file hashes and the separate release receipts as they are produced.
No Quarterback incident, policy, capture, generation or adoption action is included.

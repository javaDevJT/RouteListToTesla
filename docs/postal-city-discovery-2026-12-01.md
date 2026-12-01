# Postal-city discovery

## Problem and resulting behavior

The review capture held `34904 BUNKER HILL DR, FARMINGTON, MI`. Google returned
only partial city or unrelated street results for the original address, its
`DRIVE` spelling, and the full locality-constrained query. The same unchanged
house and street with Michigan constraints returned a nonpartial rooftop under
Farmington Hills. Reverse lookup corroborated that exact building. The offline
postal catalog associates the result's ZIP, 48331, with the supplied Farmington
postal city near the building point.

Policy `street-address-v22` adds one final discovery form for eligible unitless
US addresses with a known postal city, explicit state, and street suffix, after
ordinary forms fail and an area result has been seen. The form omits the city
from the query and retains the exact house/street and state/country constraints.
It cannot directly accept a destination. A proposal must have the exact house
number and street, one state/country/ZIP, a nonpartial rooftop, and original-city
ZIP/near-point support. The existing reverse postal-locality proof must then
confirm the same identity and point within two metres. Multiple plausible
destinations, conflicting units, unsupported ZIPs, or missing proofs remain held.

This is general postal-city discovery, not a Farmington alias table. The
catalog's coordinates provide locality evidence and are never navigation points.
The existing six-form/eight-request, per-stop deadline, owner/global budgets,
and 60 ms pacing bounds remain in force. Provider failures stop recovery.

The supplied address and OCR metadata are retained. Existing postal-city review
copy shows Google's map address. Browser and server policy versions both advance
to v22; versioned geocoding cache entries refresh without deleting saved data.

## Evidence and limits

The user approved at most twelve read-only Google lookups for this case. Seven
were used. Saved responses reproduce `NO_MATCH` in the retained v21 application
and produce `VERIFIED_BUILDING` through five fixture requests in the changed
geocoder. Those local replays make no external provider or vehicle calls.

IMG_0825 also shows `38680 Cedarbrook Ct`. The separate right-side status area
contains `44`, which appears appended in one engine's review alternative.
Tesseract PSM 6/11 and visual review support the displayed address, but two
settings of one engine are not independent three-engine qualification. The
confirmation gate remains in place; numeric suffixes are not automatically
removed from engine readings because they may be legitimate unit information.
The
original IMG_0824 containing Bunker Hill was not supplied, so its OCR is not
independently verified from the source image. The review capture supplies that
input for this geocoding reproduction.

Release status at source commit: implementation and local qualification are
recorded in the private `output/private/bunker-hill-triage-20261201/` packet.
The final package passes 401 Java tests without failures, errors, or skips;
73 browser policy/review tests also pass. The saved-response package replay
uses five loopback requests and preserves all supplied OCR metadata.
Publication, selected image identity, deployment, and production observations
require their own later receipts. Historical release receipts are preserved.

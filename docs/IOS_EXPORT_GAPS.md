# iOS export gaps (for a separate, optional iOS update — iOS source was not modified)

The iOS v3 backup (`BackupService.swift`) omits, so the Android importer reports and cannot recover:
mode / generalHealth / cycle choices; adaptive, fuel, maintenance, protein-per-pound, streak mode, disabled goals,
sleep goal, pre-session lead; preset exercises & set logs; schedule category/intensity/calendar ids; supplement
frequency/weekday; planned workouts + feed URL; sweat tests; measurements; labs; cycle entries; custom exercises;
meal slots; health-provider ids; all UserDefaults settings.

Suggested additive iOS change (version 4, backward compatible): add optional arrays/objects for each of the above
using the same field names as the SwiftData models, keep `JSONEncoder` default dates (2001 epoch) for consistency,
add `"sourceTimeZone": TimeZone.current.identifier`, and keep cycle entries behind an explicit opt-in toggle.
The Android importer already tolerates unknown fields and would read v4 once its parser is extended.

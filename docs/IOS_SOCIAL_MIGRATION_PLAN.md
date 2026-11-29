# iOS ↔ Android Friends migration plan (not executed)

Today iOS Friends uses CloudKit zone sharing + CKShare (SocialService.swift, SocialAppDelegate.swift). Android
can't join those shares. Plan:

1. Ship the Firebase backend (Auth, Firestore rules, Functions for invites/accept/revoke/messages/challenges, FCM).
2. iOS update adds a Firebase-backed social client behind a feature flag; users opt in, create an account, and
   re-invite friends with new HTTPS invite links. No personal logs migrate — only the opted-in status payload
   (goal ratios, streak if shared, 35 daily scores) that SocialService already publishes.
3. Dual-run period: iOS shows both CloudKit friends and new Friends; prompts CloudKit-only friends to re-connect.
4. Retire CloudKit sharing; delete old shares/zones on device.

Touchpoints: SocialService.swift (publish/refresh), Social.swift (status/score/challenge models — reuse as the wire
contract), FriendsViews.swift (invite flow), SocialAppDelegate.swift (push → FCM). Cross-platform friendship is a
release dependency until both clients ship.

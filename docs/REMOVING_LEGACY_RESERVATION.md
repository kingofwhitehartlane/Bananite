# Removing the old reservation menu

The old menu (`StudentReserveFood.aspx`, full-form postbacks) is kept only as a fallback.
Everything that belongs to it is isolated, and every coupling point is marked with the
comment `LEGACY-REMOVAL`.

## What is "old"

| What | Where |
|---|---|
| Old screen + ViewModel | `ui/screens/legacy/` (2 files) |
| Old site code (parser, requests, models) | `data/legacy/` (5 files) |
| One line in the repository | `StufoodRepository.kt` → `legacyReservation`, `legacyDayFoods` |

## Steps

1. **UI switch** — in `ui/screens/reservation/ReservationHost.kt`: delete the
   `LegacyReservationScreen` import, the `BackHandler`, and the `if (old)` branch; call
   `NewReservationScreen(onBack = onBack, onSwitchToOldMenu = null)`. Passing `null`
   also hides the "Switch to the old reservation menu" button (and the matching button on
   the load-failed screen). You can then inline the host into `MainActivity` if you like.
2. **Delete** the folders `ui/screens/legacy/` and `data/legacy/`.
3. **Repository** — in `StufoodRepository.kt` delete `legacyReservation` and its import.
4. The buy-food auto-search already uses the new menu (`data/reservation/NewDayFoodsLookup.kt`), so nothing else depends on the legacy code.
5. `StufoodEndpoints.LEGACY_RESERVATION` becomes unused; delete it.

Nothing in `ui/screens/reservation/newmenu/` or `data/reservation/` references legacy
code: the new menu owns its own copy of every shared piece (animations, bounce
parameters, dialogs), so deleting the old code cannot break it.




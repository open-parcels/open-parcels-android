# Decisions

Small UI decisions that may be reverted on their own. Each one is a single commit.

## bottom-right corner

- **Date:** 2026-12-10
- **Reason:** the owner watches with a floating video window (picture-in-picture) that sits in the
  bottom-right corner of the screen. Nothing important may live only there.
- **Changed:** `app/src/main/java/app/openparcels/ParcelsScreen.kt`, `ParcelList`:
  - the "Add parcel" `ExtendedFloatingActionButton` (`Modifier.align(Alignment.BottomEnd).padding(16.dp)`)
    became a `FilledTonalIconButton` next to the search field (`Row` with the search field in
    `Box(Modifier.weight(1f))`, button `Modifier.padding(top = 8.dp, end = 12.dp)`);
  - the list's bottom `contentPadding` went from 88 dp (room for the FAB) to 16 dp.
- **Revert:** `git revert` the commit titled "Decision: bottom-right corner". Edge-to-edge inset
  handling is separate and stays.

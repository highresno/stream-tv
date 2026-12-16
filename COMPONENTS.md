# Components

The standard shared component for each UI concept. Check here before building; add a row when you add one.

| Concept | Component | Where |
| --- | --- | --- |
| Tap feedback | `Modifier.tap` | ui/components/Controls.kt |
| Main action button | `PrimaryButton` | ui/components/Controls.kt |
| Secondary button | `SecondaryButton` | ui/components/Controls.kt |
| Icon button | `RoundIconButton` | ui/components/Controls.kt |
| Bottom sheet | `Sheet` | ui/components/Sheet.kt |
| Radio choice row | `OptionRow` | ui/screens/Sheets.kt |
| Place to play (phone or TV) row | `TargetRow` | ui/screens/Sheets.kt |
| Seek slider with times | `SeekBar` | ui/screens/PlayerScreen.kt (TV remote and phone player) |
| Back 10 / play-pause / forward 10 | `TransportRow` | ui/screens/PlayerScreen.kt (TV remote and phone player) |
| Next episode countdown | `UpNextCard` | ui/components/UpNextCard.kt |
| Poster / artwork | `Artwork` | ui/components/Poster.kt |
| Action row in a list (icon + accent text) | `ActionRow` | ui/screens/Sheets.kt |
| Subtitle timing controls | `SyncPanel` | ui/components/SyncPanel.kt (phone player overlay and TV remote sheet) |
| Text input | `Field` (private) | ui/screens/OnlineSheets.kt; move to components when a second screen needs it |

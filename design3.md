# DESIGN.md - Minimalist Mobile App Design System (React Native / Flutter)

## 1. Visual Theme & Atmosphere
- **Mood**: Native, tactile, calm, and frictionless (inspired by Things 3, Linear Mobile, and Apple Reminders).
- **Philosophy**: Thumb-friendly ergonomics meet visual restraint. Prioritize generous breathing room, crisp hairline separators, and subtle surface layering over heavy card shadows or visual clutter.
- **Density**: Comfortable mobile density—ample touch targets (`>= 44pt/dp`) paired with clean `16px–20px` screen margins.

## 2. Color Palette & Semantic Tokens (Light & Dark)
Define colors via a centralized theme object (`theme.light` / `theme.dark` in React Native or `ThemeExtension` / `ColorScheme` in Flutter).

| Token | Light Mode | Dark Mode | Usage |
| :--- | :--- | :--- | :--- |
| `bgCanvas` | `#FFFFFF` | `#09090B` | Main screen background |
| `bgSurface` | `#F8FAFC` | `#121215` | Grouped list backgrounds, bottom tab bar, sheets |
| `bgElevated` | `#FFFFFF` | `#1C1C20` | Cards, bottom sheets, modals, floating controls |
| `bgPressed` | `#F1F5F9` | `#27272A` | Touch ripple / press feedback state |
| `textPrimary` | `#0F172A` | `#FAFAFA` | Screen titles, primary list items, active values |
| `textSecondary` | `#475569` | `#A1A1AA` | Subtitles, list descriptions, inactive tab labels |
| `textMuted` | `#94A3B8` | `#71717A` | Placeholders, timestamps, disabled controls |
| `borderSubtle` | `#E2E8F0` | `#27272A` | `1px` / `StyleSheet.hairlineWidth` dividers & card outlines |
| `accentPrimary` | `#4F46E5` | `#6366F1` | Primary CTAs, active tabs, toggles, checkboxes |
| `accentPressed` | `#4338CA` | `#818CF8` | Pressed state for primary buttons |
| `accentSubtle` | `#EEF2FF` | `rgba(99, 102, 241, 0.16)` | Selected chips, icon badge tints, active pills |
| `statusSuccess` | `#10B981` | `#34D399` | Completed states, positive indicators |
| `statusWarning` | `#F59E0B` | `#FBBF24` | Pending alerts, caution banners |
| `statusError` | `#EF4444` | `#F87171` | Destructive actions, form validation errors |

## 3. Typography Rules
- **Font Family**: `'Pretendard'` (Cross-platform consistency) or Native System Fonts (`SF Pro` on iOS / `Roboto` on Android).
- **Monospace / Numbers**: Use `fontVariant: ['tabular-nums']` (RN) / `FontFeature.tabularFigures()` (Flutter) for timers, balances, and counters.
- **Scale & Hierarchy (pt / dp)**
  - `Screen Title (Large)`: `26` / Weight `700` / Line-height `34` / Letter-spacing `-0.4`
  - `Nav Header Title`: `17` / Weight `600` / Line-height `22` / Letter-spacing `-0.2`
  - `Section Title`: `15` / Weight `600` / Line-height `20`
  - `Body / List Primary`: `15` / Weight `400` / Line-height `22`
  - `List Secondary`: `13` / Weight `400` / Line-height `18`
  - `Caption / Tab Label`: `11` / Weight `500` / Line-height `14`

## 4. Mobile Layout, Safe Areas & Spacing
- **Base Unit**: `4pt/dp` grid (`4`, `8`, `12`, `16`, `20`, `24`, `32`).
- **Screen Margins**: `16` to `20` horizontal padding on all screen containers.
- **Safe Area Compliance**: Always wrap root screens in `SafeAreaView` (RN) or `SafeArea` (Flutter); add dynamic bottom inset padding (`insets.bottom + 16`) for floating buttons and bottom sheets.
- **Touch Targets**: Every interactive element (buttons, icons, list rows, checkboxes) must have a minimum hit area of `44x44` (`hitSlop` in RN / `minimumSize` in Flutter).

## 5. Component Styling
- **Buttons**
  - *Primary CTA*: Height `48`, Radius `12`, Background `accentPrimary`, Text `#FFFFFF` (`15`, Weight `600`). Full-width in forms/bottom sheets.
  - *Secondary*: Height `48`, Radius `12`, Background `bgElevated`, Border `1px solid borderSubtle`, Text `textPrimary`.
  - *Ghost / Text Button*: Height `40`, Transparent background, Text `accentPrimary` (`14`, Weight `600`).
- **Cards & Grouped Lists**
  - Background `bgElevated`, Border `1px solid borderSubtle`, Radius `14`, Padding `16`.
  - Elevation: Flat (`elevation: 0`, no drop shadows). Use `1px` borders in light mode and surface contrast (`#1C1C20` on `#09090B`) in dark mode.
- **Text Inputs**
  - Height `48`, Padding horizontal `14`, Radius `10`, Background `bgSurface`, Border `1px solid borderSubtle`.
  - Focus state: Border `1.5px solid accentPrimary`, Background `bgCanvas`.
- **Bottom Navigation Bar**
  - Height `56` + bottom safe area inset, Background `bgSurface`, Top border `hairlineWidth` (`borderSubtle`), Max 4–5 tabs with `22px` icons and `11px` labels.
- **Bottom Sheets & Modals**
  - Background `bgElevated`, Top corners radius `20`, centered drag handle (`36x4`, radius `2`, `borderSubtle`).

## 6. Do's & Don'ts
- **Do**: Provide tactile feedback on all pressables (`activeOpacity={0.7}` or subtle scale `0.98` in RN; `InkWell` / `HapticFeedback.lightImpact()` in Flutter).
- **Do**: Keep border radii soft and modern (`10` for inputs, `12` for buttons, `14` for cards, `20` for bottom sheets).
- **Don't**: Rely on elevation shadows (`shadowOpacity` / `elevation`) that disappear or look muddy in dark mode—use borders and surface luminance steps instead.
- **Don't**: Crowd screens with multi-column grids; stick to clean single-column vertical scroll flows.

## 7. Agent Prompt Guide
> "Strictly follow `DESIGN.md`. Build mobile screens using a flat, thumb-friendly minimalist aesthetic supporting both Light and Dark themes. Enforce >=44px touch targets, SafeArea insets, 1px hairline borders instead of drop shadows, and restrained Indigo (`#4F46E5` / `#6366F1`) solely for primary actions and active states."

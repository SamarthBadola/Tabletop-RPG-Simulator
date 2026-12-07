# Figma: what Milestone A still needs

Prepared 2026-12-06 for the person drawing the screens. Source: the screen inventory in UX and API Specification 4.3, a read of every frame name in the Figma file "TTRPG DM Tool: UX screens (draft)", page "v2 Material 3", and what the built application does after the DM walkthrough (Decision Log DEC-156).

**How far to trust this.** I read frame names and sizes, not every frame's contents. "Missing" means no frame of that name exists and the built screen has the state. Open the neighbouring frame before drawing, because some states may already sit inside a larger frame.

**Conventions to keep** (UX specification 4.12): DM screens 1660 x 900, account screens 1280 x 800, player screens 390 x 844. Every frame in a dark version and a Sky light version. Name frames `SCR-XXX-NNN Screen: state`. Add each new frame to the Index page.

## 1. Coverage

All 28 release A screens have at least one frame. Nothing is missing outright. The work is states that matter and screens whose frame no longer matches the build.

| Screen | Frames now | Status |
| --- | --- | --- |
| SCR-ACC-001 Sign in | 1 | States missing (section 3) |
| SCR-ACC-002 Register | 2 | States missing |
| SCR-ACC-003 Account | 1 | Update, states missing |
| SCR-ACC-004 Join with a code | 2 | Complete |
| SCR-ACC-005 Help | 1 | Complete |
| SCR-DM-001 Campaigns | 2 | Update |
| SCR-DM-002 Setup wizard | 6 steps drawn | States missing |
| SCR-DM-003 Campaign home | 1 | Update, states missing |
| SCR-DM-004 Players and invites | 3 | States missing |
| SCR-DM-005 Content packs | 3 | Pack detail skipped |
| SCR-DM-006 House rules | 1 | Redraw (grouped) |
| SCR-DM-007 Party | 1 | States missing |
| SCR-DM-008 Encounters list | 3 | Complete |
| SCR-DM-009 Encounter builder | 1 | Redraw, states missing |
| SCR-DM-010 Combat | many | Base frame redraw, states missing |
| SCR-DM-011 Reaction window | 5 | Complete |
| SCR-DM-012 Add or remove a combatant | 1 | Check |
| SCR-DM-013 Rest | 7 | Check preview and result |
| SCR-DM-014 Scenes and light | 4 | States missing |
| SCR-DM-015 Campaign event log | 2 | Redraw |
| SCR-DM-016 Rules reference | 5 | Spell, item, condition entries missing |
| SCR-PLY-001 My campaigns | 2 | Complete |
| SCR-PLY-002 My characters | 1 | Empty state missing |
| SCR-PLY-003 Character sheet | 1 (phone) | Desktop and DM view missing |
| SCR-PLY-004 Create a character | 6 steps, refused, going back | States missing |
| SCR-PLY-005 Level up | 4 steps | States missing |
| SCR-ADM-001 Users | 1 | States missing |
| SCR-ADM-002 This installation | 2 | Complete |

## 2. Screens to redraw or add

Ordered by how much the DM or player feels the gap. P1 changes what people do, P2 is a missing state, P3 is polish.

### P1

1. **SCR-DM-006 House rules, grouped.** The build groups 45 settings under seven headings: The table, Characters, Dice and rolls, Combat, Spells, Map light and vision, Rests and time. Draw the heading rows, the row of group links that stays in view while scrolling, and the count on a link for settings still waiting for a decision. Decide whether a group collapses. One frame each at wide and phone widths.
2. **SCR-DM-010 Combat, base layout.** Redraw the main frame with: two columns (initiative and acting panel) at the content width of a 1280 screen, three columns only at 1600 and up; the acting panel's commands as chips that open in place across the full row; Environment and hazards as a folded card; condition names as chips. Add these states as separate frames:
   - **Result line**: one status strip above the panel that reads the last command, such as "Goblin attacked Aria with scimitar: a hit. Aria took 5 slashing damage."
   - **Dying creature's turn**: a warning banner, Death save first and highlighted, other chips present but secondary.
   - **Environment and hazards open**: afflictions, poison, light, water, breath, falls.
   - **Command refused**: the message beside the command that was refused, with the form still filled in. Today it is a whole page.
   - **Spell target picked**: distance and cover fields appear only for a ticked target.
3. **SCR-DM-009 Encounter builder, setup.** Add the three things the build has and the frame lacks: the notice "No session is running" with a Start session button; the battle map card (create a blank map with name, columns and rows, assign an existing map, hand-marked walls and difficult terrain with the key); and a searchable creature picker, because the roster has about 300 entries. Also the surprised-combatants choice before Roll initiative and start.
4. **SCR-PLY-004 step 6, casters.** Review step for a Wizard or Bard: cantrips (choose N), spells (choose N), and "prepare up to N", with a live count of chosen against allowed. The wording and layout of the refusal when the count is wrong.
5. **SCR-PLY-004 step 2, Fighter.** The Fighting style field that appears under the class list once Fighter is picked, and where it sits on a phone.
6. **SCR-PLY-003 character sheet, desktop and DM view.** Only the phone sheet is drawn. Add 1660 wide with the rail: tabs (Sheet, Spells for the DM only, Inventory), dying state with death-save marks, the level-up available banner and button, the DM's edit panel, and the inventory list with its per-item "where it is" control in a compact row.
7. **Global error pages.** One frame each, dark and Sky: Page not found, Something went wrong, Session expired (sign in again and return), Not allowed, and Something changed while you were working (stale version, with a way to reload). The Request not completed frame exists and is the model.

### P2

8. **SCR-ACC-003 Account, update.** Current-session tag, a device label such as "Chrome on Linux", "Sign out here" on the current session, Password changed success banner, the forced "set a new password to continue" state after a temporary password, and field errors.
9. **SCR-ACC-001 Sign in states**: wrong username or password, too many attempts, deactivated account, session expired with return notice. **SCR-ACC-002**: code not accepted or expired, username taken, password refused with the reason.
10. **SCR-ADM-001 Users states**: the temporary password shown once after a reset, Deactivate in flight and done, no matching accounts, page links, and the phone layout where each row becomes a block.
11. **SCR-DM-004 Players and invites states**: invite just created (code shown once, Copy code, the "shown once" banner on a repeat), the invite list with active, used, expired and revoked rows, Revoke in flight, Copy address pressed and its fallback.
12. **SCR-DM-003 Campaign home states**: session none, running, paused and ended; the End session confirmation or its undo; Advance by another amount; the recap in words with an empty state; party card with a dying member.
13. **SCR-DM-015 Campaign event log, redraw**: each entry as a sentence with the creature names, the game time as `1 h 10 min`, a Details disclosure, a filter by type, Older and Newest events, empty state.
14. **SCR-DM-007 Party states**: no characters yet, Grant level action and its result, a dying or unconscious member, create a character for a player.
15. **SCR-PLY-005 Level up states**: a refused step with the message and answers kept; "Ask the DM to grant a level first"; subclass, fighting style, feat and spell choices; the 1280 layout when the DM levels a character.
16. **SCR-DM-014 Scenes states**: scene created, scene active, edit scene.
17. **SCR-DM-016 Rules reference entries**: a spell, an item and a condition entry. The specification lists all four kinds for release A and only monsters are drawn.
18. **SCR-PLY-002 My characters, empty**: "No characters yet" with Create a character.
19. **SCR-DM-005 Pack detail**: the frame skipped earlier, with name, version, counts, warnings, and the SRD review and upgrade result.
20. **SCR-DM-013 Rest**: confirm that the preview (what each character would recover) and the result both have frames. If not, draw both for a short and a long rest.
21. **SCR-DM-001 Campaigns, first run**: the build shows an empty-state card and a New campaign card that say the same thing. Decide on one card that holds the name field.
22. **SCR-DM-002 Setup**: the "use the defaults and decide later" choice on step 1, the Finish setup step, and the stale-version refusal.

### P3

23. **DM console under 1024 px** (specification 4.9, listed as not drawn). Tablet at 768 and phone at 390 for: Campaign home, Combat, Encounter builder, House rules, Log. Show the rail turning into the menu, and the stacked table pattern.
24. **Phone versions of the account and admin pages.**
25. **Loading and in-flight states** (specified in text only): a button while its command is running, a section replaced in place, the first load.
26. **Light (Sky) pair for every frame above.**

## 3. Interactive elements and components missing

Check the component library first. Items marked "exists" are in the file and only need the new variant.

| Element | What to draw | Where it is used |
| --- | --- | --- |
| Group jump bar | Chips in a row that stays in view, with an optional count badge, selected and hover states | House rules |
| Action chip | Closed chip, hover, open (the form expands across the row), disabled with the reason beside it | Combat acting panel |
| Result strip | One to four sentences, a status role, calm and urgent variants | Combat, after any command |
| Disclosure card | Closed and open, with a summary line and a one-line hint | Environment and hazards, Manage creature |
| Searchable picker | Text field that filters a long list, empty result, keyboard focus on an option | Creature, spell and character pickers |
| Copy button | Default, Copied, and the fallback where the text is selected instead | Join address, invite code |
| Step navigation button | Exists (Teal and Sky) | Wizards |
| Status tag | Active, Current, Administrator, Deactivated, Setup, Acting now, Surprised, Dying | Lists, initiative, users |
| Banner | Neutral, attention, danger and success, each with an icon and one or two lines; with an action button | Throughout |
| Field states | Outlined field with helper, error, disabled and read-only; select; number; checkbox row; password with a show toggle | Every form |
| Death save marks | Three success and three failure marks, filled and empty | Initiative card, sheet |
| Condition chip | Name only, and removable | Initiative, sheet |
| Table row, stacked | One block per row with each value labelled, row actions at the end | Users, any table on a phone |
| Undo or confirm | Decide which destructive actions confirm (End encounter, End session, Revoke invite, Deactivate user, Remove combatant) and which offer Undo, and draw that one pattern | Throughout |
| Live count | "3 of 6 chosen" beside a group of checkboxes, over and under limit | Creation and level up spells |

## 4. Decisions only you can make

- Does a House rules group collapse, or does the page stay one scroll with a jump bar?
- Confirm or Undo for destructive actions (above)?
- Does the player sheet show spells in version 1? The spellbook route is DM only today, so players have no Spells tab. If the design wants players to see their spells, that is a new screen and a build change.
- Show password toggle on sign in and register. The specification has no Confirm password field and WCAG 3.3.7 argues against one, so a toggle is the usual alternative.
- Whether the first-run Campaigns screen keeps both cards.

## 5. Not needed for Milestone A

Frames for release B screens (SCR-DM-017 to 021, SCR-PLY-006 to 010) and V2 (SCR-PLY-011) already exist and are not part of this list.

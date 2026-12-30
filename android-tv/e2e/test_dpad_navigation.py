"""Playwright-style D-pad navigation & focus regression suite for OpenSTB on Fire TV / Android TV.

Verifies that:
- Pure 4-way D-pad navigation works across every screen and LazyColumn/LazyRow/LazyVerticalGrid
  without ever dropping into an invisible container focus trap (`focused=[]`) or requiring Enter.
- Live TV defaults focus to Channel 1 (not Search), and Movies/Series default to Poster 1.
- The left navigation rail stays open and scrollable from every page including Search.
- DetailScreen blocks background focus behind the overlay and restores focus cleanly on Back.
"""

from __future__ import annotations

import pytest

from firetv_driver import FireTvDriver, NAV_RAIL_ORDER


def _require_populated_catalog(tv: FireTvDriver) -> None:
    texts = " ".join(tv.all_texts())
    if "Configure Portal" in texts:
        pytest.skip("Portal not configured/synced on target device; skipping populated-catalog assertions.")


def test_home_initial_focus_and_lazy_rows(tv: FireTvDriver) -> None:
    """Cold launch lands on a real focused CTA on Home and moves directly into LazyRows via DOWN."""
    tv.cold_launch()
    home_focus = tv.expect_focused("home_init", in_content=True)
    _require_populated_catalog(tv)
    assert home_focus.label, "Home initial CTA should have visible label"

    # DOWN from Hero CTA enters the first channel LazyRow directly (no Enter needed)
    tv.press("DOWN")
    row_item_1 = tv.expect_focused("home_lazyrow_item1", in_content=True)
    assert row_item_1.top > home_focus.top, f"Expected DOWN to move lower on screen: {home_focus} -> {row_item_1}"

    # RIGHT moves horizontally inside the LazyRow
    tv.press("RIGHT")
    row_item_2 = tv.expect_focused("home_lazyrow_item2", in_content=True)
    assert row_item_2.left > row_item_1.left, f"Expected RIGHT to move to next card: {row_item_1} -> {row_item_2}"

    # LEFT back to item 1, then LEFT into nav rail
    tv.press("LEFT")
    tv.expect_focused("home_lazyrow_back_to_item1", in_content=True)
    rail = tv.open_rail()
    assert rail.rail_destination == "Home"


def test_search_sidebar_stays_open_and_scrolls_all_items(tv: FireTvDriver) -> None:
    """On Search, opening the left nav rail keeps it open while scrolling through every rail item."""
    tv.navigate_to("Search", settle_wait=1.0)
    tv.expect_focused("search_content", in_content=True)

    # Open rail from Search -> starts on Search rail item
    node = tv.open_rail()
    assert node.rail_destination == "Search", f"Expected Search in rail, got {node}"

    # Scroll DOWN through every single rail item without the rail collapsing or leaking to the keypad
    seen = [node.rail_destination]
    for expected in NAV_RAIL_ORDER[1:]:
        tv.press("DOWN", wait=0.4)
        node = tv.expect_focused(f"search_rail_scroll_{expected}", contains=expected, in_rail=True)
        seen.append(node.rail_destination)

    assert seen == NAV_RAIL_ORDER

    # Scroll back UP to Home cleanly
    tv.press("UP", times=len(NAV_RAIL_ORDER) - 2, wait=0.35)
    tv.expect_focused("search_rail_scroll_back_home", contains="Home", in_rail=True)


def test_live_tv_initial_focus_is_channel_one_and_four_way_dpad_needs_no_enter(tv: FireTvDriver) -> None:
    """Live TV focuses Channel 1 by default and lets pure 4-way D-pad traverse every pane with no Enter."""
    ch1 = tv.navigate_to("Live TV", settle_wait=1.6)
    _require_populated_catalog(tv)

    # Initial focus MUST be Channel #1, NOT top Search toolbar
    assert "Search" not in ch1.label, f"Live TV focused Search instead of Channel 1: {ch1}"
    assert ch1.left >= 550 and ch1.top >= 100, f"Expected initial focus on center channel row, got {ch1}"

    # Single DOWN immediately moves to Channel #2 (no Enter!)
    tv.press("DOWN")
    ch2 = tv.expect_focused("live_down_ch2", in_content=True)
    assert ch2.top > ch1.top, f"Expected DOWN to move from ch1 ({ch1.bounds}) to ch2 ({ch2.bounds})"
    assert ch2.label != ch1.label

    # UP x2 climbs back to ch1 and then to top toolbar (Search / List / Cards / Guide)
    tv.press("UP")
    tv.expect_focused("live_up_ch1", in_content=True)
    tv.press("UP")
    toolbar = tv.expect_focused("live_up_toolbar", any_of=["Search", "List", "Cards", "Guide"])
    assert toolbar.top < 120

    # Single DOWN from top toolbar enters a visible channel directly (regression guard for LazyColumn trap!)
    tv.press("DOWN")
    reentered = tv.expect_focused("live_toolbar_down_to_channel", in_content=True)
    assert reentered.top >= 100 and reentered.left >= 550, f"Expected channel row below toolbar, got {reentered}"

    # LEFT enters Groups LazyColumn directly (no Enter!)
    tv.press("LEFT")
    group1 = tv.expect_focused("live_left_to_group", in_content=True)
    assert group1.left < 500, f"Expected focus in left GROUPS pane, got {group1}"

    # DOWN scrolls inside Groups LazyColumn
    tv.press("DOWN")
    group2 = tv.expect_focused("live_group_down", in_content=True)
    assert group2.top > group1.top, f"Expected DOWN to move to next group: {group1} -> {group2}"

    # RIGHT jumps directly back into Channels LazyColumn (no Enter!)
    tv.press("RIGHT")
    back_ch = tv.expect_focused("live_right_to_channel", in_content=True)
    assert back_ch.left >= 550, f"Expected focus back in Channels pane, got {back_ch}"


def test_live_tv_cards_mode_lazy_row_and_grid_entry(tv: FireTvDriver) -> None:
    """Live TV Cards mode lets DOWN enter category LazyRow and channel LazyVerticalGrid without Enter."""
    tv.navigate_to("Live TV", settle_wait=1.4)
    _require_populated_catalog(tv)

    # Climb to top toolbar and select Cards
    tv.press("UP", times=2, wait=0.45)
    for _ in range(4):
        node = tv.expect_focused("live_cards_seek_toolbar")
        if "Cards" in node.label:
            break
        tv.press("RIGHT", wait=0.4)
    tv.expect_focused("live_cards_selected", contains="Cards")
    tv.press("CENTER", wait=0.8)

    # First DOWN enters CategoryFilterStrip LazyRow directly (no Enter!)
    tv.press("DOWN")
    chip = tv.expect_focused("live_cards_down_lazyrow", in_content=True)
    assert 100 <= chip.top <= 230, f"Expected category chip in LazyRow, got {chip}"

    # Second DOWN enters Channel Cards LazyVerticalGrid directly (no Enter!)
    tv.press("DOWN")
    card = tv.expect_focused("live_cards_down_lazygrid", in_content=True)
    assert card.top >= 210, f"Expected channel card in LazyVerticalGrid, got {card}"

    # Restore List mode cleanly so subsequent sessions start in classic List view
    tv.press("UP", times=2, wait=0.45)
    for _ in range(4):
        node = tv.expect_focused("live_restore_list_seek")
        if "List" in node.label:
            tv.press("CENTER", wait=0.6)
            break
        tv.press("LEFT", wait=0.4)


def test_movies_initial_focus_is_poster_one_and_grid_dpad_needs_no_enter(tv: FireTvDriver) -> None:
    """Movies focuses Poster 1 by default and traverses toolbar, poster grid, and Groups without Enter."""
    p1 = tv.navigate_to("Movies", settle_wait=1.6)
    _require_populated_catalog(tv)

    # Initial focus MUST be Poster #1, NOT Search
    assert "Search" not in p1.label, f"Movies focused Search instead of Poster 1: {p1}"
    assert p1.left >= 600 and p1.top >= 100, f"Expected focus on first poster in grid, got {p1}"

    # RIGHT moves to Poster #2, DOWN moves to Row 2 (no Enter!)
    tv.press("RIGHT")
    p2 = tv.expect_focused("movies_right_p2", in_content=True)
    assert p2.left > p1.left, f"Expected RIGHT to move to column 2: {p1} -> {p2}"

    tv.press("DOWN")
    row2 = tv.expect_focused("movies_down_row2", in_content=True)
    assert row2.top > p2.top, f"Expected DOWN to move to row 2: {p2} -> {row2}"

    # UP x2 climbs to top toolbar (Search / Newest / Rating / A-Z / Sync)
    tv.press("UP", times=2, wait=0.5)
    toolbar = tv.expect_focused("movies_up_toolbar", any_of=["Search", "Newest", "Rating", "A–Z", "Sync"])
    assert toolbar.top < 120

    # Single DOWN from toolbar lands directly on a visible poster (regression guard for LazyVerticalGrid trap!)
    tv.press("DOWN")
    poster = tv.expect_focused("movies_toolbar_down_to_poster", in_content=True)
    assert poster.top >= 100 and poster.left >= 600, f"Expected poster below toolbar, got {poster}"

    # Move LEFT across to Groups LazyColumn directly (no Enter!)
    group = poster
    for step in range(4):
        if group.left < 500:
            break
        tv.press("LEFT", wait=0.45)
        group = tv.expect_focused(f"movies_left_to_group_{step}", in_content=True)
    assert group.left < 500, f"Expected focus inside Movies GROUPS pane, got {group}"

    # RIGHT returns directly to a visible poster (no Enter!)
    tv.press("RIGHT")
    back_poster = tv.expect_focused("movies_right_to_poster", in_content=True)
    assert back_poster.left >= 600, f"Expected focus back on poster grid, got {back_poster}"


def test_movie_detail_blocks_background_focus_and_back_restores_movies(tv: FireTvDriver) -> None:
    """Opening DetailScreen keeps focus inside Detail (never leaks behind) and BACK returns cleanly."""
    # Ensure a fresh Movies mount even if the preceding test already ended on Movies.
    if tv.open_rail(prefer_back=True).rail_destination == "Movies":
        tv.navigate_to("Home", settle_wait=0.8)
    poster = tv.navigate_to("Movies", settle_wait=1.5)
    _require_populated_catalog(tv)
    assert "Search" not in poster.label and poster.left >= 600 and poster.top >= 100, (
        f"Expected focus on first movie poster before opening Detail, got {poster}"
    )

    tv.press("CENTER", wait=1.3)
    play_btn = tv.expect_focused("detail_play_focused", any_of=["Play", "Resume", "Watch"])

    # Pressing LEFT/UP inside DetailScreen must NEVER leak focus to the background Movies rail or grid
    tv.press("LEFT", wait=0.45)
    after_left = tv.expect_focused("detail_left_no_leak", in_rail=False)
    assert "All Movies" not in after_left.label

    tv.press("UP", wait=0.45)
    after_up = tv.expect_focused("detail_up_no_leak", in_rail=False)
    assert "Newest" not in after_up.label and "All Movies" not in after_up.label

    # BACK closes DetailScreen and leaves valid focus on Movies
    tv.press("BACK", wait=0.9)
    restored = tv.expect_focused("detail_back_restored", in_content=True)
    assert restored.label != play_btn.label or restored.top != play_btn.top


def test_series_initial_focus_is_poster_one_and_grid_dpad_needs_no_enter(tv: FireTvDriver) -> None:
    """Series focuses Poster 1 by default and traverses grid + Groups with pure D-pad."""
    s1 = tv.navigate_to("Series", settle_wait=1.6)
    _require_populated_catalog(tv)

    assert "Search" not in s1.label, f"Series focused Search instead of Poster 1: {s1}"
    assert s1.left >= 600 and s1.top >= 100, f"Expected focus on first series poster, got {s1}"

    tv.press("RIGHT")
    s2 = tv.expect_focused("series_right_s2", in_content=True)
    assert s2.left > s1.left

    tv.press("DOWN")
    row2 = tv.expect_focused("series_down_row2", in_content=True)
    assert row2.top > s2.top

    # LEFT across to Groups pane directly
    node = row2
    for step in range(4):
        if node.left < 500:
            break
        tv.press("LEFT", wait=0.45)
        node = tv.expect_focused(f"series_left_group_{step}", in_content=True)
    assert node.left < 500


def test_settings_portal_and_groups_lazy_column_dpad_traversal(tv: FireTvDriver) -> None:
    """Settings Portal fields and Groups LazyColumn enter directly via DPAD_DOWN without Enter."""
    tab = tv.navigate_to("Settings", settle_wait=1.2)
    assert "Portal" in tab.label or tab.top < 160

    # Portal tab: DOWN enters editable form fields smoothly
    tv.press("DOWN")
    field = tv.expect_focused("settings_portal_field", in_content=True)
    assert field.top > 200

    # Back UP to tabs, move RIGHT x2 to Groups tab, press CENTER
    tv.press("UP")
    for _ in range(4):
        t = tv.expect_focused("settings_seek_groups_tab")
        if "Groups" in t.label:
            break
        tv.press("RIGHT", wait=0.4)
    tv.expect_focused("settings_groups_tab", contains="Groups")
    tv.press("CENTER", wait=0.8)

    # First DOWN hits filter bar ("Live TV" chip)
    tv.press("DOWN")
    chip = tv.expect_focused("settings_groups_filter_chip", any_of=["Live TV", "Movies", "Series", "Show All"])

    # Second DOWN enters Groups LazyColumn directly (regression guard for Settings Groups trap!)
    tv.press("DOWN")
    row1 = tv.expect_focused("settings_groups_lazy_row1", any_of=["Pin", "Pinned", "Visible", "Hidden"])
    assert row1.top > chip.top

    # Third DOWN moves to the second group row inside LazyColumn
    tv.press("DOWN")
    row2 = tv.expect_focused("settings_groups_lazy_row2", any_of=["Pin", "Pinned", "Visible", "Hidden"])
    assert row2.top > row1.top


def test_my_list_focus_and_rail_return(tv: FireTvDriver) -> None:
    """My List always exposes a valid focus target and returns cleanly to the nav rail."""
    tv.navigate_to("My List", settle_wait=1.2)
    tv.expect_focused("my_list_init", in_content=True)
    rail = tv.open_rail()
    assert rail.rail_destination == "My List"

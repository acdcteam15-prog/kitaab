package com.pdfreader.app.ui.settings

import android.view.View

/** What a section of the Settings page is made of. */
internal sealed class SetItem

/** A small title inside a section. */
internal class SetHead(val title: String) : SetItem()

/** A line of explanation. */
internal class SetNote(val text: String) : SetItem()

/**
 * One row: a title, the current value under it, and what a tap does.
 * [on]: not null makes it a switch in that position ([click] turns it). [warn]: the value needs attention.
 */
internal class SetRow(
    val icon: Int, val title: String, val value: String? = null, val chevron: Boolean = true, val danger: Boolean = false,
    val on: Boolean? = null, val warn: Boolean = false, val click: () -> Unit
) : SetItem()

/** A row that is built by hand (the brightness slider). [title] is what the search looks at. */
internal class SetView(val title: String, val build: () -> View) : SetItem()

/** A part of the page that opens and closes. [rows] is asked again after every change, so it always shows what is saved. */
internal class SetSection(
    val id: String, val icon: Int, val title: String, val summary: () -> String, val alert: () -> Int = { 0 }, val rows: () -> List<SetItem>
)

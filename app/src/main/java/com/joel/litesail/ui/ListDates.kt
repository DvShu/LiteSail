package com.joel.litesail.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.joel.litesail.databinding.ItemListDateBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun <Entry, Row> groupRowsByDate(
    entries: Iterable<Entry>,
    previousDay: LocalDate? = null,
    dateOf: (Entry) -> LocalDate?,
    dayRow: (LocalDate) -> Row,
    entryRow: (Entry) -> Row
): List<Row> = buildList {
    var lastDay = previousDay
    for (entry in entries) {
        val day = dateOf(entry)
        if (day != null && day != lastDay) add(dayRow(day))
        add(entryRow(entry))
        lastDay = day
    }
}

internal class ListDateHeader(private val inflater: LayoutInflater) {
    private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
        .withLocale(inflater.context.resources.configuration.locales[0])

    fun bind(date: LocalDate, convertView: View?, parent: ViewGroup, label: String? = null): View {
        val item = convertView?.let(ItemListDateBinding::bind) ?: ItemListDateBinding.inflate(inflater, parent, false)
        item.root.text = label ?: dateFormat.format(date)
        return item.root
    }
}

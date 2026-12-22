package com.example.notecraft.ui

import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal fun WorkspaceTabs(inSpaces: Boolean, switch: () -> Unit) {
    PrimaryTabRow(selectedTabIndex = if (inSpaces) 1 else 0) {
        Tab(selected = !inSpaces, onClick = { if (inSpaces) switch() }, text = { Text("Ghi chú") })
        Tab(selected = inSpaces, onClick = { if (!inSpaces) switch() }, text = { Text("Phòng") })
    }
}

package com.example.notecraft.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.notecraft.R

@Composable
fun AssistantButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        AssistantIcon(Modifier.size(30.dp), "Mở trợ lý AI")
    }
}

@Composable
fun AssistantIcon(modifier: Modifier, description: String? = null) {
    Image(painterResource(R.drawable.ic_note_assistant), description, modifier)
}

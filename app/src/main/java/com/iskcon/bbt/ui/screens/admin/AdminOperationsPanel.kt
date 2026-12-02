package com.iskcon.bbt.ui.screens.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.data.BbtRepository
import com.iskcon.bbt.ui.components.SectionTitle
import kotlinx.coroutines.launch

@Composable
internal fun AdminOperationsPanel(repo: BbtRepository, onMsg: (String) -> Unit) {
    val books by repo.catalogState.collectAsState()
    val stalls by repo.stallsState.collectAsState()
    val scope = rememberCoroutineScope()
    var selectedBookId by remember(books) { mutableStateOf(books.firstOrNull()?.id.orEmpty()) }
    var selectedStallId by remember(stalls) { mutableStateOf(stalls.firstOrNull()?.id.orEmpty()) }
    var quantity by remember { mutableStateOf("10") }
    var bookMenu by remember { mutableStateOf(false) }
    var stallMenu by remember { mutableStateOf(false) }
    val selectedBook = books.firstOrNull { it.id == selectedBookId }
    val selectedStall = stalls.firstOrNull { it.id == selectedStallId }
    val qty = quantity.toIntOrNull()

    Column(
        Modifier.fillMaxWidth()
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SectionTitle("Inventory operations", "Record real quantities in this device database")
        Box {
            OutlinedTextField(
                value = selectedBook?.let { "${it.title} · ${it.language}" } ?: "Select a book",
                onValueChange = {},
                readOnly = true,
                label = { Text("Book") },
                modifier = Modifier.fillMaxWidth()
            )
            Box(Modifier.matchParentSize().clickable { bookMenu = true })
            DropdownMenu(expanded = bookMenu, onDismissRequest = { bookMenu = false }) {
                books.forEach { book ->
                    DropdownMenuItem(
                        text = { Text("${book.title} · ${book.language}") },
                        onClick = { selectedBookId = book.id; bookMenu = false }
                    )
                }
            }
        }
        Box {
            OutlinedTextField(
                value = selectedStall?.name ?: "Select a stall",
                onValueChange = {},
                readOnly = true,
                label = { Text("Destination stall") },
                modifier = Modifier.fillMaxWidth()
            )
            Box(Modifier.matchParentSize().clickable { stallMenu = true })
            DropdownMenu(expanded = stallMenu, onDismissRequest = { stallMenu = false }) {
                stalls.forEach { stall ->
                    DropdownMenuItem(
                        text = { Text(stall.name) },
                        onClick = { selectedStallId = stall.id; stallMenu = false }
                    )
                }
            }
        }
        OutlinedTextField(
            value = quantity,
            onValueChange = { quantity = it.filter(Char::isDigit).take(6) },
            label = { Text("Quantity (whole books)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val book = selectedBook
                    val amount = qty
                    if (book == null || amount == null || amount <= 0) {
                        onMsg("Select a book and enter a quantity greater than zero")
                    } else scope.launch {
                        val ok = repo.receiveToGodown(book.id, amount)
                        onMsg(if (ok) "Godown receipt saved: $amount × ${book.title}" else "Receipt failed")
                    }
                },
                enabled = books.isNotEmpty() && qty != null && qty > 0,
                modifier = Modifier.weight(1f)
            ) { Text("Receive to godown") }
            Button(
                onClick = {
                    val book = selectedBook
                    val stall = selectedStall
                    val amount = qty
                    if (book == null || stall == null || amount == null || amount <= 0) {
                        onMsg("Select a book, stall and valid quantity")
                    } else scope.launch {
                        val ok = repo.issueToStall(book.id, stall.id, amount)
                        onMsg(if (ok) "Transfer dispatched: $amount × ${book.title} to ${stall.name}" else "Dispatch failed; check godown stock")
                    }
                },
                enabled = books.isNotEmpty() && stalls.isNotEmpty() && qty != null && qty > 0,
                modifier = Modifier.weight(1f)
            ) { Text("Dispatch to stall") }
        }
        Text("Dispatch deducts godown stock immediately. Stall stock increases only when the transfer is received.", color = Color.White.copy(alpha = 0.72f))
    }
}

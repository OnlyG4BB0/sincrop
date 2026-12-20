package com.sincrop.dialer.ui

import android.content.Intent
import android.provider.CallLog
import android.provider.ContactsContract
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sincrop.dialer.data.Contact
import com.sincrop.dialer.data.ContactsRepo
import com.sincrop.dialer.data.RecentCall
import com.sincrop.dialer.sincrop.Prefs
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Preferiti", Icons.Filled.Star),
    Tab("Recenti", Icons.Filled.Schedule),
    Tab("Contatti", Icons.Filled.People),
)

@Composable
fun HomeScreen(
    dialRequest: String?,
    onDialConsumed: () -> Unit,
    isDefault: Boolean,
    onRequestDefault: () -> Unit,
) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(1) }
    var query by rememberSaveable { mutableStateOf("") }
    var showPad by rememberSaveable { mutableStateOf(false) }
    var padInitial by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var myNumber by remember { mutableStateOf(Prefs.myNumber(ctx)) }
    var showSettings by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    LaunchedEffect(dialRequest) {
        if (dialRequest != null) {
            padInitial = dialRequest
            showPad = true
            onDialConsumed()
        }
    }

    val contacts by produceState(emptyList<Contact>(), refresh) {
        value = withContext(Dispatchers.IO) { ContactsRepo.contacts(ctx) }
    }
    val recents by produceState(emptyList<RecentCall>(), refresh) {
        value = withContext(Dispatchers.IO) { ContactsRepo.recents(ctx) }
    }

    Scaffold(
        topBar = { SearchBar(query, onSettings = { showSettings = true }) { query = it } },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i; query = "" },
                        icon = { Icon(t.icon, null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { padInitial = ""; showPad = true },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ) { Icon(Icons.Filled.Dialpad, "Tastierino") }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!isDefault) DefaultBanner(onRequestDefault)
            else if (myNumber == null) NumberBanner { showSettings = true }
            when {
                query.isNotBlank() -> {
                    val q = query.trim().lowercase()
                    val digits = ContactsRepo.normalize(q)
                    ContactsList(contacts.filter { c ->
                        c.name.lowercase().contains(q) ||
                            (digits.isNotEmpty() && c.numbers.any { ContactsRepo.normalize(it).contains(digits) })
                    }, showCreate = false)
                }
                tab == 0 -> Favorites(contacts.filter { it.starred })
                tab == 1 -> Recents(recents)
                else -> ContactsList(contacts, showCreate = true)
            }
        }
    }

    if (showSettings) {
        NumberDialog(myNumber.orEmpty(), onDismiss = { showSettings = false }) {
            Prefs.setMyNumber(ctx, it)
            com.sincrop.dialer.sincrop.Push.register(ctx)
            myNumber = Prefs.myNumber(ctx)
            showSettings = false
        }
    }

    if (showPad) {
        DialpadSheet(initial = padInitial, contacts = contacts, onDismiss = { showPad = false })
    }
}

@Composable
private fun SearchBar(query: String, onSettings: () -> Unit, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text("Cerca contatti") },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, "Cancella") }
            else IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Impostazioni") }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier
            .statusBarsPadding()
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun DefaultBanner(onClick: () -> Unit) {
    Column(
        Modifier
            .padding(16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(16.dp)
    ) {
        Text("Sincrop non è ancora l'app Telefono predefinita", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text("Serve per mostrare le chiamate in arrivo con il pulsante Sincrop.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Button(onClick = onClick) { Text("Imposta come predefinita") }
    }
}

@Composable
private fun NumberBanner(onClick: () -> Unit) {
    Column(
        Modifier
            .padding(16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(16.dp)
    ) {
        Text("Inserisci il tuo numero per usare Sincrop", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text("Serve per farti richiamare con Sincrop dagli altri telefoni.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Button(onClick = onClick) { Text("Inserisci numero") }
    }
}

@Composable
private fun NumberDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Il tuo numero Sincrop") },
        text = {
            Column {
                Text("Il numero di questo telefono, ad esempio +39 333 1234567.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = value, onValueChange = { value = it }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    placeholder = { Text("+39 …") },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = ContactsRepo.normalize(value).length >= 8, onClick = { onSave(value) }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Favorites(favs: List<Contact>) {
    val ctx = LocalContext.current
    if (favs.isEmpty()) {
        EmptyState("Nessun preferito.\nAggiungi una stella ai contatti in Google Contatti e compariranno qui.")
        return
    }
    LazyVerticalGrid(GridCells.Adaptive(104.dp), contentPadding = PaddingValues(12.dp)) {
        items(favs, key = { it.id }) { c ->
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { placeCall(ctx, c.numbers.first()) }
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(c.name, 80.dp, c.photo)
                Spacer(Modifier.height(8.dp))
                Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Recents(recents: List<RecentCall>) {
    val ctx = LocalContext.current
    if (recents.isEmpty()) { EmptyState("Nessuna chiamata recente"); return }
    val groups = remember(recents) {
        recents.groupBy {
            when {
                DateUtils.isToday(it.date) -> "Oggi"
                DateUtils.isToday(it.date + DateUtils.DAY_IN_MILLIS) -> "Ieri"
                else -> "Più vecchie"
            }
        }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.ITALIAN) }
    val dayFmt = remember { SimpleDateFormat("d MMM", Locale.ITALIAN) }
    LazyColumn {
        groups.forEach { (header, list) ->
            item(key = "h_$header") { SectionHeader(header) }
            items(list, key = { it.id }) { r ->
                val missed = r.type == CallLog.Calls.MISSED_TYPE || r.type == CallLog.Calls.REJECTED_TYPE
                val (icon, label) = when (r.type) {
                    CallLog.Calls.OUTGOING_TYPE -> Icons.AutoMirrored.Filled.CallMade to "In uscita"
                    CallLog.Calls.MISSED_TYPE -> Icons.AutoMirrored.Filled.CallMissed to "Persa"
                    CallLog.Calls.REJECTED_TYPE -> Icons.AutoMirrored.Filled.CallMissed to "Rifiutata"
                    else -> Icons.AutoMirrored.Filled.CallReceived to "In arrivo"
                }
                val title = r.name ?: r.number.ifEmpty { "Numero privato" }
                val time = if (DateUtils.isToday(r.date) || header == "Ieri") timeFmt.format(r.date) else dayFmt.format(r.date)
                ListItem(
                    leadingContent = { Avatar(title, 44.dp) },
                    headlineContent = {
                        Text(title, color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    },
                    supportingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, null, Modifier.size(16.dp), tint = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(4.dp))
                            Text("$label · $time")
                        }
                    },
                    trailingContent = {
                        if (r.number.isNotEmpty()) IconButton(onClick = { placeCall(ctx, r.number) }) { Icon(Icons.Filled.Call, "Chiama") }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactsList(contacts: List<Contact>, showCreate: Boolean) {
    val ctx = LocalContext.current
    var expanded by remember { mutableStateOf<Long?>(null) }
    val grouped = remember(contacts) {
        contacts.groupBy { c -> c.name.firstOrNull { it.isLetter() }?.uppercaseChar() ?: '#' }
    }
    LazyColumn {
        if (showCreate) {
            item(key = "create") {
                ListItem(
                    leadingContent = {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PersonAdd, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    },
                    headlineContent = { Text("Crea nuovo contatto") },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        ctx.startActivity(Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI))
                    },
                )
            }
        }
        if (contacts.isEmpty()) {
            item { EmptyState("Nessun contatto.\nControlla che l'account Google sia sincronizzato e che Sincrop possa leggere i contatti.") }
        }
        grouped.forEach { (letter, list) ->
            stickyHeader(key = "l_$letter") {
                Text(
                    letter.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 24.dp, top = 8.dp, bottom = 4.dp),
                )
            }
            items(list, key = { it.id }) { c ->
                Column {
                    ListItem(
                        leadingContent = { Avatar(c.name, 44.dp, c.photo) },
                        headlineContent = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { expanded = if (expanded == c.id) null else c.id },
                    )
                    if (expanded == c.id) {
                        c.numbers.forEach { n ->
                            Row(
                                Modifier.fillMaxWidth().clickable { placeCall(ctx, n) }.padding(start = 76.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(n, style = MaterialTheme.typography.bodyLarge)
                                Icon(Icons.Filled.Call, "Chiama", tint = CallGreen)
                            }
                        }
                        HorizontalDivider(Modifier.padding(start = 76.dp, top = 4.dp))
                    }
                }
            }
        }
    }
}

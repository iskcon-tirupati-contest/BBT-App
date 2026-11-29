package com.iskcon.bbt.ui.screens.role

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.data.BbtRepository
import com.iskcon.bbt.domain.UserRole
import com.iskcon.bbt.ui.components.GlowButton
import com.iskcon.bbt.ui.components.HeroBackdrop
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.NavyDeep
import kotlinx.coroutines.delay

@Composable
fun RoleSelectScreen(
    repo: BbtRepository,
    onContinue: (UserRole) -> Unit
) {
    var show by remember { mutableStateOf(false) }
    var selectedRole by remember { mutableStateOf(UserRole.SELLER) }
    var stallId by remember { mutableStateOf("s1") }
    var stallMenu by remember { mutableStateOf(false) }
    val stalls by repo.stallsState.collectAsState()
    val ready by repo.ready.collectAsState()
    val selectedStall = stalls.firstOrNull { it.id == stallId } ?: stalls.firstOrNull()

    LaunchedEffect(Unit) {
        delay(80)
        show = true
    }

    HeroBackdrop(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedVisibility(show, enter = fadeIn() + slideInVertically { it / 4 }) {
                Column {
                    Text("Hare Kṛṣṇa 🙏", color = GoldSoft, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Choose your demo mode",
                        color = Color.White,
                        style = MaterialTheme.typography.displayLarge
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Prototype preview only — sign-in and live data are not connected yet.",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.height(28.dp))

                    RoleCard(
                        title = "Admin / Godown",
                        subtitle = "Receive stock · Issue to stalls · Reports",
                        icon = Icons.Outlined.AdminPanelSettings,
                        selected = selectedRole == UserRole.ADMIN,
                        onClick = { selectedRole = UserRole.ADMIN }
                    )
                    Spacer(Modifier.height(12.dp))
                    RoleCard(
                        title = "Stall Seller",
                        subtitle = "Sample POS · My stock · Day-close preview",
                        icon = Icons.Outlined.Storefront,
                        selected = selectedRole == UserRole.SELLER,
                        onClick = { selectedRole = UserRole.SELLER }
                    )

                    if (selectedRole == UserRole.SELLER) {
                        Spacer(Modifier.height(16.dp))
                        Text("Active stall", color = GoldSoft, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.1f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { stallMenu = true }
                        ) {
                            Text(
                                selectedStall?.let { "${it.name} · ${it.area}" } ?: "Loading stall list…",
                                color = Color.White,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        DropdownMenu(expanded = stallMenu, onDismissRequest = { stallMenu = false }) {
                            stalls.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text("${s.name} · ${s.area}") },
                                    onClick = {
                                        stallId = s.id
                                        stallMenu = false
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(28.dp))
                    if (!ready) {
                        Text("Preparing the local database…", color = GoldSoft, style = MaterialTheme.typography.bodyLarge)
                    } else GlowButton(
                        text = if (selectedRole == UserRole.ADMIN) "Enter Admin Console" else "Open Stall POS",
                        onClick = {
                            repo.login(selectedRole, selectedStall?.id ?: "s1")
                            onContinue(selectedRole)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun RoleCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) Gold else Color.White.copy(alpha = 0.08f)
    val fg = if (selected) NavyDeep else Color.White
    val sub = if (selected) NavyDeep.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.7f)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) NavyDeep else Gold, modifier = Modifier.size(30.dp))
        Spacer(Modifier.size(14.dp))
        Column {
            Text(title, color = fg, style = MaterialTheme.typography.titleLarge)
            Text(subtitle, color = sub, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

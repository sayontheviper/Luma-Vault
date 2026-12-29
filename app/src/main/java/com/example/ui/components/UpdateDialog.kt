package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.model.UpdateAction
import com.example.model.UpdateState
import com.example.ui.theme.LumaGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SilverText

/** Offers a newer build, then shows its download. */
@Composable
fun UpdateDialog(
    build: Int,
    megabytes: Long,
    notes: List<String>,
    state: UpdateState,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = ObsidianElevated,
        title = { Text("Update available") },
        text = {
            Column {
                Text("Build $build of Luma Vault is ready · $megabytes MB", color = SilverText)
                if (notes.isNotEmpty()) {
                    Text("What's new", modifier = Modifier.padding(top = 10.dp))
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        notes.forEach {
                            Text("•  $it", style = MaterialTheme.typography.bodySmall, color = SilverText,
                                modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                // Progress and anything that went wrong
                if (state.busy || state.action != UpdateAction.DOWNLOAD || state.message.startsWith("Couldn't")) {
                    Text(state.message, style = MaterialTheme.typography.bodySmall, color = SilverText)
                }
            }
        },
        confirmButton = {
            // Nothing left to press if the build can't be installed over this one
            if (state.action != UpdateAction.CHECK) {
                Button(
                    onClick = onUpdate,
                    enabled = !state.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = LumaGold, contentColor = ObsidianBlack),
                    modifier = Modifier.testTag("update_now"),
                ) {
                    Text(if (state.action == UpdateAction.INSTALL) "Install" else "Update now")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onLater, modifier = Modifier.testTag("update_later")) {
                Text("Update later", color = SilverText)
            }
        },
    )
}

package com.ancher.vision.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ancher.vision.domain.model.Connection
import com.ancher.vision.domain.model.ConnectionState

@Composable
fun ConnectionCard(
    connection: Connection,
    onReconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = connection.label.ifBlank { connection.peerId },
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.height(4.dp))
                ConnectionStateChip(state = connection.state)
            }
            if (connection.state.isTerminal) {
                IconButton(onClick = onReconnect) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reconnect")
                }
            }
        }
    }
}

@Composable
private fun ConnectionStateChip(state: ConnectionState) {
    val (color, label) = when (state) {
        ConnectionState.CONNECTED    -> MaterialTheme.colorScheme.primaryContainer   to "Connected"
        ConnectionState.CONNECTING   -> MaterialTheme.colorScheme.secondaryContainer to "Connecting…"
        ConnectionState.RECONNECTING -> MaterialTheme.colorScheme.tertiaryContainer  to "Reconnecting…"
        ConnectionState.FAILED       -> MaterialTheme.colorScheme.errorContainer     to "Failed"
        ConnectionState.CLOSED       -> MaterialTheme.colorScheme.surfaceVariant     to "Closed"
        ConnectionState.IDLE         -> MaterialTheme.colorScheme.surfaceVariant     to "Idle"
    }
    Surface(color = color, shape = MaterialTheme.shapes.small) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

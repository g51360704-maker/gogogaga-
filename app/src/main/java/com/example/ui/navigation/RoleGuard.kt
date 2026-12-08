package com.example.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.model.UserRole

object AppRoutes {
    const val FEED = "feed"
    const val UPLOAD = "upload"
    const val PROFILE = "profile"
    const val ADMIN = "admin"
}

/**
 * RBAC Middleware / Route Guard preventing standard users (role != "admin")
 * from entering or rendering the Admin Dashboard, paired with server-side
 * Firestore Security Rules enforcement (`isAdmin()`).
 */
@Composable
fun RoleGuard(
    requiredRole: UserRole,
    userState: UiState<UserAccount?>,
    onAccessDeniedRedirect: () -> Unit,
    content: @Composable (UserAccount) -> Unit
) {
    when (userState) {
        is UiState.Loading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        is UiState.Error -> {
            AccessDeniedScreen(
                reason = userState.message,
                onBackToFeed = onAccessDeniedRedirect
            )
        }

        is UiState.Success -> {
            val account = userState.data
            if (account != null && account.parsedRole == requiredRole && !account.hasBannedStatus()) {
                content(account)
            } else {
                AccessDeniedScreen(
                    reason = "403 Forbidden: พื้นที่นี้จำกัดเฉพาะผู้ดูแลระบบ (Role: ${requiredRole.raw}) เท่านั้น",
                    onBackToFeed = onAccessDeniedRedirect
                )
            }
        }
    }
}

@Composable
private fun AccessDeniedScreen(
    reason: String,
    onBackToFeed: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = "Access denied",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(40.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "ไม่มีสิทธิ์เข้าถึงหน้านี้",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = onBackToFeed,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.testTag("rbac_back_to_feed_button")
        ) {
            Text("กลับสู่หน้าฟีดหลัก")
        }
    }
}

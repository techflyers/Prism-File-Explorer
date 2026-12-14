package com.techflyers.compose.file.explorer.screen.textEditor.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.common.ui.Space

@Composable
fun InfoBar(
    subtitle: String,
    languageBadge: String? = null,
    onLanguageClick: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .background(color = colorScheme.surfaceContainer),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Space(16.dp)
        Text(
            modifier = Modifier
                .weight(1f)
                .alpha(0.7f)
                .animateContentSize(),
            text = subtitle,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!languageBadge.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = colorScheme.secondaryContainer.copy(alpha = 0.7f),
                modifier = if (onLanguageClick != null) {
                    Modifier.clickable(onClick = onLanguageClick)
                } else {
                    Modifier
                }
            ) {
                Text(
                    text = languageBadge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            modifier = Modifier
                .alpha(0.65f)
                .animateContentSize(),
            text = "UTF-8",
            fontSize = 10.sp
        )
        Space(16.dp)
    }
}

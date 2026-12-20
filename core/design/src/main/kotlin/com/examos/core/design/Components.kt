package com.examos.core.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.examos.core.model.PaletteState
import com.examos.core.model.QuestionValidationStatus
import com.examos.core.model.VerificationStatus

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun ValidationStatusBadge(status: QuestionValidationStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        QuestionValidationStatus.VERIFIED -> ExamOsColors.VerifiedGreenBg to ExamOsColors.VerifiedGreen
        QuestionValidationStatus.NEEDS_REVIEW -> ExamOsColors.ReviewAmberBg to ExamOsColors.ReviewAmber
        QuestionValidationStatus.INCOMPLETE -> ExamOsColors.ReviewAmberBg to ExamOsColors.ReviewAmber
        QuestionValidationStatus.ANSWER_MISSING -> ExamOsColors.ErrorRedBg to ExamOsColors.ErrorRed
        QuestionValidationStatus.PARSING_FAILED -> ExamOsColors.ErrorRedBg to ExamOsColors.ErrorRed
    }
    StatusPill(text = status.label, containerColor = bg, contentColor = fg, modifier = modifier)
}

@Composable
fun VerificationStatusBadge(status: VerificationStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        VerificationStatus.EDITABLE_TEMPLATE -> ExamOsColors.ReviewAmberBg to ExamOsColors.ReviewAmber
        VerificationStatus.USER_VERIFIED -> ExamOsColors.IndigoContainer to ExamOsColors.IndigoPrimary
        VerificationStatus.OFFICIAL_VERIFIED -> ExamOsColors.VerifiedGreenBg to ExamOsColors.VerifiedGreen
    }
    StatusPill(text = status.label, containerColor = bg, contentColor = fg, modifier = modifier)
}

@Composable
fun PaletteQuestionTile(
    number: Int,
    state: PaletteState,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (state) {
        PaletteState.NOT_VISITED -> ExamOsColors.PaletteNotVisited to ExamOsColors.PaletteNotVisitedText
        PaletteState.VISITED_UNANSWERED -> ExamOsColors.PaletteVisitedUnanswered to Color.White
        PaletteState.ANSWERED -> ExamOsColors.PaletteAnswered to Color.White
        PaletteState.MARKED_FOR_REVIEW -> ExamOsColors.PaletteMarked to Color.White
        PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW -> ExamOsColors.PaletteAnsweredMarked to Color.White
    }
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .then(
                if (isCurrent) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(8.dp))
                else Modifier
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = fg,
                textAlign = TextAlign.Center
            )
            if (state == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(ExamOsColors.VerifiedGreenBg)
                )
            }
        }
    }
}

@Composable
fun MetricSummaryCard(
    title: String,
    value: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SectionTitleRow(
    title: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        if (actionLabel != null && onActionClick != null) {
            TextButton(onClick = onActionClick) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun DestructiveConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = ExamOsColors.ErrorRed)
            ) {
                Text(confirmText, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

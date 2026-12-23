package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One confirmation at a time. A missing reply can only be checked before any new submission. */
@Composable
internal fun GroupConfirmation(
    a: MainActivity,
    view: SharedView,
    state: GroupState,
    draft: GroupDraft,
    pending: PendingReview?,
    dismiss: () -> Unit,
    submit: (ReviewChange) -> Unit,
) {
    val current = draft.form
    draft.review?.let { review ->
        val uncertain = pending?.change?.operation == review.operation
        val stale = review.isStale(view)
        if (state.issue == "unknown_save" && !uncertain) {
            val returnToGroup: () -> Unit = {
                draft.review = null
                dismiss()
            }
            AlertDialog(
                onDismissRequest = returnToGroup,
                title = { Text(tr("Check the current schedule", "Revisa el horario actual")) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(groupError("unknown_save"))
                        Text(review.prompt, Modifier.padding(top = 12.dp))
                    }
                },
                confirmButton = {
                    PlainButton(returnToGroup) {
                        Text(tr("Back to review", "Volver a revisar"))
                    }
                },
            )
        } else if (stale && !state.saving && !uncertain) {
            val latest = view.group(review.body.optString("group"))
            val revised = current?.withLatest(view)
            val back: () -> Unit = {
                if (revised != null) draft.form = revised
                draft.review = null
                dismiss()
            }
            AlertDialog(
                onDismissRequest = back,
                title = { Text(tr("The group changed", "El grupo cambió")) },
                text = {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(a.changeSummary(current?.group, latest))
                        if (revised != null)
                            Hint(
                                tr(
                                    "Your draft is here. Review it against the new details.",
                                    "Se conserva tu borrador. Compáralo con los datos nuevos.",
                                ),
                            )
                        if (current != null && revised == null)
                            Hint(
                                tr(
                                    "The original item is gone. You can still copy your draft.",
                                    "El elemento original ya no está disponible. Puedes copiar tu borrador.",
                                ),
                            )
                    }
                },
                confirmButton = {
                    PlainButton(back) {
                        Text(
                            if (current == null) tr("View group", "Ver grupo")
                            else tr("Back to draft", "Volver al borrador"),
                        )
                    }
                },
            )
        } else
            ConfirmChange(
                review,
                state.saving,
                {
                    draft.review = null
                    dismiss()
                },
                message = state.issue.takeIf { it.isNotBlank() }?.let(::groupError).orEmpty(),
                checkingResult = uncertain,
                allowCancel = false,
            ) {
                submit(review)
            }
    }
}

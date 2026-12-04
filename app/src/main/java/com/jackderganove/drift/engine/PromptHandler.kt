package com.jackderganove.drift.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/**
 * Turns Gecko's web prompts (alert/confirm/prompt, <select>, <input type=file|date>, HTTP auth,
 * navigator.share …) into [UiPrompt]s or Activity calls.
 */
class PromptHandler(
    private val context: Context,
    private val queue: PromptQueue,
    private val scope: CoroutineScope,
    private val bridge: () -> ActivityBridge?,
) : PromptDelegate {

    private fun <T : PromptDelegate.BasePrompt> respond(
        prompt: T,
        build: (GeckoResult<PromptResponse>) -> UiPrompt,
    ): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val ui = build(result)
        queue.show(ui)
        // Page navigated away / prompt cancelled by content: close our dialog too
        prompt.setDelegate(object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(p: PromptDelegate.BasePrompt) {
                queue.answer(ui.id)
            }
        })
        return result
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt) =
        respond(prompt) { r ->
            val id = queue.nextId()
            UiPrompt.Alert(id, prompt.title, prompt.message.orEmpty()) {
                queue.answer(id); r.complete(prompt.dismiss())
            }
        }

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt) =
        respond(prompt) { r ->
            val id = queue.nextId()
            UiPrompt.Confirm(id, prompt.title, prompt.message.orEmpty()) { ok ->
                queue.answer(id)
                r.complete(
                    prompt.confirm(
                        if (ok) PromptDelegate.ButtonPrompt.Type.POSITIVE else PromptDelegate.ButtonPrompt.Type.NEGATIVE,
                    ),
                )
            }
        }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt) =
        respond(prompt) { r ->
            val id = queue.nextId()
            UiPrompt.TextInput(id, prompt.title, prompt.message, prompt.defaultValue.orEmpty()) { text ->
                queue.answer(id)
                r.complete(if (text == null) prompt.dismiss() else prompt.confirm(text))
            }
        }

    override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt) =
        respond(prompt) { r ->
            val id = queue.nextId()
            val opts = prompt.authOptions
            val passwordOnly = opts.flags and PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
            UiPrompt.Login(
                id = id,
                title = prompt.title ?: "Anmeldung erforderlich",
                message = prompt.message,
                passwordOnly = passwordOnly,
                initialUser = opts.username.orEmpty(),
                onResult = { user, pass ->
                    queue.answer(id)
                    r.complete(if (passwordOnly) prompt.confirm(pass) else prompt.confirm(user, pass))
                },
                onCancel = { queue.answer(id); r.complete(prompt.dismiss()) },
            )
        }

    override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt) =
        respond(prompt) { r ->
            val id = queue.nextId()
            val items = buildList {
                fun add(choices: Array<PromptDelegate.ChoicePrompt.Choice>) {
                    for (c in choices) {
                        if (c.separator) continue
                        val group = c.items
                        if (group != null) {
                            add(UiPrompt.ChoiceItem(c.id, c.label, false, false, isHeader = true))
                            add(group)
                        } else {
                            add(UiPrompt.ChoiceItem(c.id, c.label, c.selected, !c.disabled, isHeader = false))
                        }
                    }
                }
                add(prompt.choices)
            }
            UiPrompt.Choice(
                id = id,
                title = prompt.title ?: prompt.message,
                items = items,
                multiple = prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE,
            ) { selected ->
                queue.answer(id)
                r.complete(
                    when {
                        selected == null -> prompt.dismiss()
                        prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE -> prompt.confirm(selected.toTypedArray())
                        else -> prompt.confirm(selected.first())
                    },
                )
            }
        }

    override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt) =
        respond(prompt) { r ->
            val id = queue.nextId()
            UiPrompt.TextInput(id, prompt.title ?: "Farbe (#RRGGBB)", null, prompt.defaultValue ?: "#7aa2f7") { text ->
                queue.answer(id)
                val valid = text?.trim()?.takeIf { Regex("^#[0-9a-fA-F]{6}$").matches(it) }
                r.complete(if (valid == null) prompt.dismiss() else prompt.confirm(valid.lowercase()))
            }
        }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val id = queue.nextId()
        queue.show(
            UiPrompt.Confirm(id, "Seite verlassen?", "Eingaben auf dieser Seite gehen eventuell verloren.", "Verlassen", "Bleiben") { ok ->
                queue.answer(id)
                result.complete(prompt.confirm(if (ok) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
            },
        )
        return result
    }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val id = queue.nextId()
        queue.show(
            UiPrompt.Confirm(id, "Erneut senden?", "Die Seite schickt Formulardaten noch einmal ab.", "Senden") { ok ->
                queue.answer(id)
                result.complete(prompt.confirm(if (ok) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
            },
        )
        return result
    }

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val activity = bridge()
        if (activity == null) {
            result.complete(prompt.dismiss())
            return result
        }
        scope.launch {
            val uris = runCatching {
                activity.pickFiles(
                    mimeTypes = prompt.mimeTypes?.filter { it.isNotBlank() }?.toTypedArray() ?: emptyArray(),
                    multiple = prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE,
                    capture = prompt.capture != PromptDelegate.FilePrompt.Capture.NONE,
                )
            }.getOrDefault(emptyList())
            result.complete(
                when {
                    uris.isEmpty() -> prompt.dismiss()
                    prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE -> prompt.confirm(context, uris.toTypedArray())
                    else -> prompt.confirm(context, uris.first())
                },
            )
        }
        return result
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val activity = bridge()
        if (activity == null) {
            result.complete(prompt.dismiss())
            return result
        }
        scope.launch {
            val value = runCatching { activity.pickDateTime(prompt.type, prompt.defaultValue) }.getOrNull()
            result.complete(if (value == null) prompt.dismiss() else prompt.confirm(value))
        }
        return result
    }

    override fun onSharePrompt(session: GeckoSession, prompt: PromptDelegate.SharePrompt): GeckoResult<PromptResponse> {
        val activity = bridge() ?: return GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.FAILURE))
        activity.share(prompt.title, prompt.text, prompt.uri)
        return GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.SUCCESS))
    }
}

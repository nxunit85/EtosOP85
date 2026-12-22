package com.worktools.emptylog

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class ActionKind { CALL, EMAIL, WEB }

private data class ContactAction(val label: String, val kind: ActionKind, val target: String)

private data class Contact(
    val title: String,
    val about: String,
    val details: List<String>,
    val actions: List<ContactAction>,
    val highlight: Boolean = false,
)

private const val SPEAK_UP_PORTAL = "https://secure.ethicspoint.com/domain/media/en/gui/7392/index.html"

private val CONTACTS: List<Contact> get() = listOf(
    Contact(
        title = t("HR Service Desk – Ahold Delhaize"),
        about = t("HR questions and employee data requests. Named as Etos's HR Service Desk in the Etos privacy statement."),
        details = listOf(t("Email: {0}", "hr.helpdesk@aholddelhaize.com")),
        actions = listOf(ContactAction(t("Email"), ActionKind.EMAIL, "hr.helpdesk@aholddelhaize.com")),
    ),
    Contact(
        title = t("Speak Up / Ethics Line"),
        about = t("Official reporting channel for misconduct by management, intimidation or policy violations. Available 24/7, anonymous reporting possible. Covers Albert Heijn, Etos and Gall & Gall."),
        details = listOf(
            t("Phone: +31 20 323 2345"),
            t("PIN: 9958 (enter when asked)"),
            t("Email: {0}", "compliance@ah.nl"),
        ),
        actions = listOf(
            ContactAction(t("Call"), ActionKind.CALL, "+31203232345"),
            ContactAction(t("Email"), ActionKind.EMAIL, "compliance@ah.nl"),
            ContactAction(t("Online"), ActionKind.WEB, SPEAK_UP_PORTAL),
        ),
        highlight = true,
    ),
    Contact(
        title = t("Global Ethics Department"),
        about = t("Ethics and compliance concerns across the whole Ahold Delhaize group."),
        details = listOf(t("Email: {0}", "ethics@aholddelhaize.com")),
        actions = listOf(ContactAction(t("Email"), ActionKind.EMAIL, "ethics@aholddelhaize.com")),
    ),
    Contact(
        title = t("Data Protection Officer"),
        about = t("Questions about your personal data."),
        details = listOf(t("Email: {0}", "dpo@aholddelhaize.com")),
        actions = listOf(ContactAction(t("Email"), ActionKind.EMAIL, "dpo@aholddelhaize.com")),
    ),
    Contact(
        title = t("Etos customer service"),
        about = "",
        details = listOf(t("Phone: 088 659 4245")),
        actions = listOf(ContactAction(t("Call"), ActionKind.CALL, "+31886594245")),
    ),
    Contact(
        title = t("Etos media relations"),
        about = "",
        details = listOf(t("Phone: 088 659 20 20")),
        actions = listOf(ContactAction(t("Call"), ActionKind.CALL, "+31886592020")),
    ),
)

/** Opens the dialer / mail app / browser. Nothing is called or sent without you confirming in that app. */
private fun runAction(context: Context, action: ContactAction) {
    val intent = when (action.kind) {
        ActionKind.CALL -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + action.target))
        ActionKind.EMAIL -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + action.target))
        ActionKind.WEB -> Intent(Intent.ACTION_VIEW, Uri.parse(action.target))
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, t("No app found to open this"), Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun ContactsScreen(logoSpace: Float, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader(t("Contacts"), onBack)
        Spacer(Modifier.height(8.dp))
        CONTACTS.forEach { c ->
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        c.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = if (c.highlight) EtosBlue else Ink,
                    )
                    if (c.about.isNotEmpty()) {
                        Text(c.about, style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer {
                        Column {
                            c.details.forEach { d ->
                                Text(d, fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Ink)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        c.actions.forEach { a ->
                            IndustrialButton(
                                onClick = { runAction(context, a) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                base = when (a.kind) {
                                    ActionKind.CALL -> OkGreen
                                    ActionKind.EMAIL -> EtosBlue
                                    ActionKind.WEB -> Gunmetal
                                },
                                contentColor = if (a.kind == ActionKind.WEB) HazardYellow else Color.White,
                                rivets = false,
                                depth = 4.dp,
                            ) {
                                IndustrialLabel(a.label, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Text(
            t("Tapping a button only opens your phone, mail or browser app. Nothing is sent until you do it there."),
            style = MaterialTheme.typography.bodySmall,
            color = Ink,
            modifier = Modifier.padding(4.dp),
        )
        Spacer(Modifier.height(16.dp))
    }
}

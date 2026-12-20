package com.example.myapplication.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.myapplication.ui.theme.GeistFontFamily
import com.example.myapplication.ui.theme.SpaceGroteskFontFamily
import com.example.myapplication.ui.theme.VazirmatnFontFamily

private const val DEVELOPER_SUPPORT_EMAIL = "codenameamir.ai@gmail.com"
private const val PRIVACY_POLICY_URL =
    "https://github.com/CodeNameAmir/AALMS/blob/main/PRIVACY_POLICY.md"

private data class PolicySection(
    val heading: String,
    val body: String
)

private val EnglishPolicySections = listOf(
    PolicySection(
        heading = "1. Data We Handle",
        body = "Logbook stores only the data you create: your username, a salted BCrypt password hash, log messages, categories, tags, optional local file attachments, API tokens, and app preferences. It does not access contacts, location, SMS, call logs, camera, or advertising IDs."
    ),
    PolicySection(
        heading = "2. Local vs. Cloud Storage",
        body = "In Local SQLite mode, all logs and files remain strictly on your device. In Supabase Postgres mode, your workspace data and session tokens are transmitted over HTTPS to Supabase so your logs stay synced."
    ),
    PolicySection(
        heading = "3. Embedded Local Web Dashboard",
        body = "When you manually start Logbook Server, the app hosts an HTTP/SSE dashboard on your local Wi-Fi network protected by your account credentials or API tokens. It stops whenever you turn it off."
    ),
    PolicySection(
        heading = "4. No Ads or Tracking",
        body = "Logbook contains zero advertising SDKs, zero third-party behavioral analytics, and never sells or shares your data."
    ),
    PolicySection(
        heading = "5. Deletion & Contact",
        body = "You can export or delete logs, attachments, and tokens in the app at any time. To permanently delete your account and all associated data (Local or Cloud), open Settings → Account & Security → Delete Account and confirm with your password. Uninstalling also removes all local data. If you no longer have access to the app, you may request cloud account deletion by emailing $DEVELOPER_SUPPORT_EMAIL."
    )
)

private val PersianPolicySections = listOf(
    PolicySection(
        heading = "۱. اطلاعات ذخیره‌شده",
        body = "دفترچه لاگ فقط اطلاعاتی را که خودتان ثبت می‌کنید نگه می‌دارد: نام کاربری، هش رمزعبور (BCrypt)، متن لاگ‌ها، دسته‌بندی‌ها، برچسب‌ها، فایل‌های پیوست لوکال، توکن‌های API و تنظیمات برنامه. برنامه هیچ دسترسی به مخاطبین، موقعیت مکانی، پیامک، تماس‌ها، دوربین یا شناسه تبلیغاتی ندارد."
    ),
    PolicySection(
        heading = "۲. حالت لوکال و ابری",
        body = "در حالت دیتابیس لوکال (SQLite)، تمام لاگ‌ها و فایل‌ها فقط روی گوشی شما باقی می‌مانند. در حالت Supabase Postgres، داده‌های فضای کاری و توکن نشست از طریق HTTPS به سرور Supabase منتقل و همگام‌سازی می‌شوند."
    ),
    PolicySection(
        heading = "۳. داشبورد وب محلی (Wi-Fi)",
        body = "هنگامی که به‌صورت دستی سرور وب را روشن می‌کنید، داشبورد فقط در شبکه وای‌فای محلی شما در دسترس است و ورود به آن با نام کاربری و رمزعبور یا توکن API محافظت می‌شود."
    ),
    PolicySection(
        heading = "۴. بدون تبلیغات و ردیابی",
        body = "این برنامه هیچ‌گونه SDK تبلیغاتی یا سرویس ردیابی رفتار کاربر ندارد و اطلاعات شما را به هیچ شخص ثالثی نمی‌فروشد."
    ),
    PolicySection(
        heading = "۵. حذف حساب، اطلاعات و ارتباط با توسعه‌دهنده",
        body = "هر زمان می‌توانید لاگ‌ها، فایل‌ها و توکن‌ها را در برنامه حذف یا خروجی بگیرید. برای حذف دائمی حساب کاربری و تمام داده‌های آن (لوکال یا ابری)، به مسیر تنظیمات ← حساب و امنیت ← حذف حساب (Delete Account) بروید و با رمزعبور تایید کنید. حذف نصب برنامه نیز تمام داده‌های لوکال را پاک می‌کند. اگر به برنامه دسترسی ندارید، می‌توانید از طریق ایمیل $DEVELOPER_SUPPORT_EMAIL درخواست حذف حساب ابری دهید."
    )
)

@Composable
fun PrivacyPolicyDialog(
    isPersian: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val layoutDirection = if (isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr
    val bodyFont = if (isPersian) VazirmatnFontFamily else GeistFontFamily
    val displayFont = if (isPersian) VazirmatnFontFamily else SpaceGroteskFontFamily
    val sections = if (isPersian) PersianPolicySections else EnglishPolicySections

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        Dialog(onDismissRequest = onDismiss) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .testTag("privacy_policy_dialog")
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Policy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = if (isPersian) "سیاست حریم خصوصی" else "Privacy Policy",
                            fontFamily = displayFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isPersian) "آخرین به‌روزرسانی: ۱۷ دسامبر ۲۰۲۶" else "Effective Date: December 17, 2026",
                        fontFamily = bodyFont,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        sections.forEach { sec ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = sec.heading,
                                    fontFamily = bodyFont,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = sec.body,
                                    fontFamily = bodyFont,
                                    fontSize = 12.5.sp,
                                    lineHeight = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))
                                    )
                                }
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("privacy_policy_web_link")
                        ) {
                            Text(
                                text = if (isPersian) "مشاهده در وب" else "View Online",
                                fontFamily = bodyFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                        }

                        Button(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("privacy_policy_close_button")
                        ) {
                            Text(
                                text = if (isPersian) "بستن" else "Close",
                                fontFamily = bodyFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

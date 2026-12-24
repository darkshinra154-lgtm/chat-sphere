export async function sendBrevoEmail({ config, toEmail, toName = '', subject, htmlContent, textContent }) {
  if (!config.brevoApiKey || !config.brevoSenderEmail) {
    return {
      sent: false,
      reason: 'BREVO_NOT_CONFIGURED',
      message: 'مفتاح Brevo API أو بريد المرسل غير مهيأ على الخادم.',
    };
  }

  const response = await fetch('https://api.brevo.com/v3/smtp/email', {
    method: 'POST',
    headers: {
      accept: 'application/json',
      'content-type': 'application/json',
      'api-key': config.brevoApiKey,
    },
    body: JSON.stringify({
      sender: {
        name: config.brevoSenderName || 'ديجيتال Digital',
        email: config.brevoSenderEmail,
      },
      to: [{ email: toEmail, name: toName || toEmail }],
      subject,
      htmlContent,
      textContent,
    }),
  });

  if (!response.ok) {
    const errText = await response.text().catch(() => '');
    return {
      sent: false,
      reason: 'BREVO_API_ERROR',
      status: response.status,
      message: `فشل إرسال البريد عبر Brevo (HTTP ${response.status})`,
      detail: errText.slice(0, 200),
    };
  }

  const body = await response.json().catch(() => ({}));
  return { sent: true, messageId: body.messageId || null };
}

export function buildOtpEmailTemplate({ otp, purpose, appName = 'ديجيتال Digital' }) {
  const isReset = purpose === 'password_reset';
  const title = isReset ? 'استعادة كلمة المرور' : 'تأكيد بريدك الإلكتروني';
  const desc = isReset
    ? 'استخدم الرمز التالي لإعادة تعيين كلمة المرور الخاصة بحسابك.'
    : 'استخدم الرمز التالي لتفعيل حسابك الجديد.';

  const safeOtp = String(otp).replace(/[^0-9]/g, '');
  const htmlContent = `
    <div dir="rtl" style="font-family: 'Segoe UI', Tahoma, sans-serif; background:#f5f8f8; padding:24px;">
      <div style="max-width:480px; margin:auto; background:#ffffff; border-radius:16px; padding:28px; border:1px solid #d6e2e5;">
        <h2 style="color:#0e4d5c; margin-top:0;">${appName} — ${title}</h2>
        <p style="color:#476067; font-size:15px;">${desc}</p>
        <div style="background:#ceeaf0; color:#04242c; font-size:28px; font-weight:700; letter-spacing:8px; text-align:center; padding:16px; border-radius:12px; margin:20px 0;">
          ${safeOtp}
        </div>
        <p style="color:#476067; font-size:13px;">الرمز صالح لمدة 10 دقائق ويُستخدم مرة واحدة فقط. إذا لم تطلب هذا الرمز، تجاهل الرسالة.</p>
      </div>
    </div>`;

  const textContent = `${appName} - ${title}\n${desc}\nرمز التحقق: ${safeOtp}\nصالح لمدة 10 دقائق.`;
  return { subject: `${appName}: ${title}`, htmlContent, textContent };
}

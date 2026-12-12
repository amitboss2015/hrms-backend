# Minimal free-trial company signup

Branch: `feature/trial-minimal-signup`

## Public URL
- Marketing: https://chandrahr.in/welcome → **Start Free Trial**
- Form: https://chandrahr.in/register
- After activation login: https://chandrahr.in/login

## User flow
1. Enter **mobile** → OTP (MSG91 SMS when configured)
2. Enter **email** → OTP (email)
3. System creates pending registration with **auto company name** (`Company-XXXXXX`)
4. Activation link emailed
5. On activate: tenant + admin user created (trial **30 days**, **200 employees**)
6. Welcome email with **login URL, company name, tenant ID, username, temporary password**, quick-start guide

## APIs
- `POST /api/public/trial/otp/send` `{ channel: PHONE|EMAIL, phone?, email? }`
- `POST /api/public/trial/otp/verify` `{ channel, phone?, email?, otp }` → `verifiedToken`
- `POST /api/public/trial/register` `{ phone, email, phoneToken, emailToken }`
- Existing `GET /api/public/activate/{token}`

## Ops
Configure `MSG91_*` on the server for real SMS. Without MSG91, phone OTP still works if `app.trial.dev-expose-otp=true` (dev only).

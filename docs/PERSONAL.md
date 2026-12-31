# Set up a personal space

Use a dedicated Supabase project. The SQL restricts registration for the entire project. Applying it to another app could lock out its users.

1. In the Supabase SQL editor, run both files in [supabase/migrations](../supabase/migrations) in filename order. The second corrects the filename rule for PostgreSQL. Complete both before you add an account.
2. After setup, [configuration.sql](../supabase/tests/configuration.sql) checks the grants and bucket without reading any workspace content. To check a fresh installation, run [isolation.sql](../supabase/tests/isolation.sql) as one transaction. The script runs only before an Auth account exists and rolls back the test data.
3. In a private SQL editor session, replace the sample email below with the lowercase email you control. Run the statement once. Never commit your edited copy.

```sql
insert into ow_private.owner(email) values ('owner@example.invalid');
```

4. Go to **Authentication → Users → Add user → Create new user**. Enter that address and a unique password. Enable **Auto Confirm User** only for the account you control. The first confirmed identity is pinned by UUID. If you already invited the user, follow the email instructions below. Avoid deleting and recreating a confirmed user, since the new identity will have a different UUID.
5. On your own computer, run the following command from this repository. Enter the project URL and publishable key from the dashboard when prompted. The script writes a new file in your home folder and refuses to overwrite an existing one.

```sh
python3 tools/personal-profile.py
```

6. Transfer the JSON privately to Android. Select **Open personal space → Choose project file**. Compare the displayed address with the URL in the dashboard before entering your password. Sign in with the separate workspace account. Supabase dashboard credentials are never needed in the app.
7. Save a short note. Refresh, close the app and reopen it. Create a task due today and check Calendar. Upload a disposable file to Drive, save a copy, compare the contents and delete the test file. Sign out under Personal settings. Use **Forget project** to clear the connection.

## Sign in with a link or a code

1. Open **Personal space** and import the project file. Check that the displayed project matches the one in your dashboard.
2. Enter the email address you registered, then select **Send sign-in email**. The app requests a message for an existing account. It cannot create an account.
3. In the newest message, press and hold the confirmation or login button. Select **Copy link**. Avoid opening the link in your browser. If the message contains a numeric code, you can type it instead.
4. Return to the app. Paste into **Email code or link** and select **Sign in**. Clear the copied link from any clipboard history. Never share the link, code or a screenshot of it.
5. If the browser opened a local address or you saw an expiration error, request a new message and repeat the steps. After several attempts you may have to wait for mail rate limits to reset. The built-in Supabase mailer restricts delivery to project team members.

The app accepts direct Supabase signup, invite and login links for the selected project. It ignores the redirect and posts the verification details directly to Auth. A mail provider may wrap a link in a tracking URL. The app rejects wrapped links. If that happens, have the project administrator put the following in the **Magic Link** and **Confirm signup** templates under **Authentication → Emails → Templates**. Save each and request a fresh message.

```html
<p>Your Open Workspace sign-in code is {{ .Token }}</p>
```

You can also select **Use password** if you have a separate Auth password. An invitation alone does not create one. See [Supabase’s passwordless email guide](https://supabase.com/docs/guides/auth/auth-email-passwordless).

## Where the data goes

The profile contains a project address and a publishable key. Keep it out of screenshots, public issues and source control. A profile alone cannot grant access to your notes or files. Never import a profile from a stranger or put an admin key, password or user token in one.

Android Keystore protects the on-device profile and rotating session. The app connects directly to Supabase Auth, PostgREST and Storage. It does not create public file links. A copy saved in a folder or another app is outside these controls. Sign-out clears the local session and requests revocation for this device. If the service was unreachable, revoke the session in the dashboard as well.

## Limits

You need a connection to read and save. The app lists 40 results per page. Notes and task details allow up to 32,000 characters. Calendar shows open tasks with due dates, including overdue items. Foreground file transfers are limited to 10 MiB each. The project administrator can access the data. Keep a separate backup and monitor your project quotas.

Team chat, collaborative Office editing and push use separate services. Personal space doesn't require the upstream server or an Office license.

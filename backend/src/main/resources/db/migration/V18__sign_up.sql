-- Sign-up (BIZ-01, ../Doc/endpoints.html): a new shop's owner confirms their e-mail address before
-- they can sign in. Expand-only (INV-13): a new column with a default, and a wider check.

-- True from sign-up until the owner opens the e-mailed link. False for everyone else: invited people
-- prove their address by accepting their invitation, and existing accounts stay as they are.
alter table app_user add column email_unverified boolean not null default false;

-- A link that confirms a new shop's e-mail address, beside password resets and invitations.
alter table account_link drop constraint account_link_purpose_check;
alter table account_link add constraint account_link_purpose_check
    check (purpose in ('PASSWORD_RESET', 'INVITATION', 'EMAIL_VERIFICATION'));

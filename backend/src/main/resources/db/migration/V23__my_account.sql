-- My account (ADMA-11, ../Doc/data-dictionary.html): expand only (INV-13).
--   app_user.language: the language the person chose; empty until then, when the browser's is used.
--   refresh_token.user_agent: the browser that signed in, as it said, to list sign-ins on A-90.
alter table app_user
    add column language text check (language in ('en', 'si', 'ta'));

alter table refresh_token
    add column user_agent text check (char_length(user_agent) <= 300);

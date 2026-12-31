-- These checks can also run after account creation. All results must be true.
select
  (select count(*)=1 from ow_private.owner) as single_owner_configured,
  (select relrowsecurity from pg_class where oid='public.personal_items'::regclass) as rls_enabled,
  (select count(*)=1 from pg_policies where schemaname='public' and tablename='personal_items' and policyname='owner_items') as owner_policy,
  not has_table_privilege('anon','public.personal_items','select,insert,update,delete') as no_anon_grant,
  not has_any_column_privilege('anon','public.personal_items','insert,update,select') as no_anon_columns,
  not has_table_privilege('authenticated','ow_private.owner','select,insert,update,delete') as allowlist_hidden,
  not has_column_privilege('authenticated','public.personal_items','owner_id','insert,update') as owner_immutable,
  not has_column_privilege('authenticated','public.personal_items','revision','update') as revision_immutable,
  (select not public and file_size_limit=10485760 from storage.buckets where id='personal-files') as private_bucket,
  (select count(*)=3 from pg_policies where schemaname='storage' and tablename='objects'
   and policyname in ('personal_read','personal_write','personal_delete')) as file_policies,
  (select count(*)=1 from pg_trigger where tgrelid='auth.users'::regclass and tgname='ow_check_registration' and tgenabled='O') as signup_restriction;

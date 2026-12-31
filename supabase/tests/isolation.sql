-- Run once in the SQL editor on a NEW project before creating any real users.
-- Every fixture lives only inside this transaction.
begin;
do $$ begin
  if exists (select 1 from auth.users) or exists(select 1 from ow_private.owner where user_id is not null)
     then raise exception 'Fresh project required'; end if;
  if has_table_privilege('anon','public.personal_items','select') or
     has_table_privilege('authenticated','ow_private.owner','select') or
     has_column_privilege('authenticated','public.personal_items','revision','update')
     then raise exception 'Excessive grants'; end if;
end $$;
insert into ow_private.owner(email) values ('sample@example.invalid') on conflict(single) do update set email=excluded.email;
do $$ begin
  begin
    insert into auth.users(id,email,email_confirmed_at) values(gen_random_uuid(),'outsider@example.invalid',now());
    raise exception 'Outsider was accepted';
  exception when raise_exception then
    if sqlerrm <> 'Registration is restricted' then raise; end if;
  end;
end $$;
insert into auth.users(id,email) values('11111111-1111-4111-8111-111111111111','sample@example.invalid');
insert into auth.sessions(id,user_id) values ('22222222-2222-4222-8222-222222222222','11111111-1111-4111-8111-111111111111');
set local role authenticated;
set local request.jwt.claims='{"sub":"11111111-1111-4111-8111-111111111111","session_id":"22222222-2222-4222-8222-222222222222","role":"authenticated"}';
do $$ begin
  if ow_private.current_owner() is not null then raise exception 'Unconfirmed access'; end if;
end $$;
reset role;
update auth.users set email_confirmed_at=now() where id='11111111-1111-4111-8111-111111111111';
set local role authenticated;
insert into public.personal_items(kind,title) select 'task', 'test ' || n from generate_series(1,1000) n;
insert into public.personal_items(kind,title,body) values('note','Draft',repeat('x',32000));
update public.personal_items set done=true where kind='task' and revision=1;
do $$ begin
  if (select count(*) from public.personal_items where revision=2 and done) <> 1000 then raise exception 'Revision failure'; end if;
  update public.personal_items set title='stale' where kind='task' and revision=1;
  if found then raise exception 'Stale update'; end if;
  begin
    insert into public.personal_items(kind,title,done) values('note','bad',true);
    raise exception 'Invalid document accepted';
  exception when check_violation then null; end;
  begin
    insert into storage.objects(bucket_id,name,owner_id) values('personal-files','33333333-3333-4333-8333-333333333333/44444444-4444-4444-8444-444444444444--YQ',auth.uid()::text);
    raise exception 'Foreign folder write';
  exception when insufficient_privilege then null; end;
end $$;
insert into storage.objects(bucket_id,name,owner_id) values ('personal-files',auth.uid()::text||'/44444444-4444-4444-8444-444444444444--YQ',auth.uid()::text);
do $$ begin
  if (select count(*) from storage.objects where bucket_id='personal-files')<>1 then raise exception 'Owner read failed'; end if;
end $$;
set local request.jwt.claims='{"sub":"33333333-3333-4333-8333-333333333333","session_id":"22222222-2222-4222-8222-222222222222","role":"authenticated"}';
do $$ begin
  if exists(select 1 from public.personal_items) or exists(select 1 from storage.objects) then raise exception 'Cross-account read'; end if;
  delete from public.personal_items;
  if found then raise exception 'Cross-account delete'; end if;
  begin
    insert into public.personal_items(kind,title) values('task','Bad');
    raise exception 'Cross-account write';
  exception when insufficient_privilege then null; end;
end $$;
set local request.jwt.claims='{"sub":"11111111-1111-4111-8111-111111111111","session_id":"22222222-2222-4222-8222-222222222222","role":"authenticated"}';
delete from public.personal_items where kind='note';
reset role;
delete from auth.sessions where id='22222222-2222-4222-8222-222222222222';
set local role authenticated;
do $$ begin
  if exists(select 1 from public.personal_items) or exists(select 1 from storage.objects) then raise exception 'Revoked session read'; end if;
end $$;
reset role;
rollback;
select (select count(*) from auth.users) as accounts, (select count(*) from public.personal_items) as items,
       (select count(*) from storage.objects where bucket_id='personal-files') as files;

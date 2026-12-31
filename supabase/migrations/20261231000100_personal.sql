-- For a dedicated personal project only. Other sign-ups are blocked.
create schema if not exists ow_private;
revoke all on schema ow_private from public, anon, authenticated;
grant usage on schema ow_private to authenticated;

create table ow_private.owner (
    single boolean primary key default true check (single),
    email text not null check (email = lower(trim(email)) and length(email) > 3),
    user_id uuid unique
);
revoke all on ow_private.owner from public, anon, authenticated;
alter table ow_private.owner enable row level security;

-- Never let a second identity take over a confirmed account, even if the user is deleted.
create function ow_private.check_registration() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.email is null or new.is_anonymous is true or not exists (
        select 1 from ow_private.owner o where o.email = lower(new.email)
        and (o.user_id is null or o.user_id = new.id)
    ) then
        raise exception 'Registration is restricted';
    end if;
    if new.email_confirmed_at is not null then
        update ow_private.owner set user_id = new.id
        where email = lower(new.email) and (user_id is null or user_id = new.id);
        if not found then raise exception 'Registration is restricted'; end if;
    end if;
    return new;
end;
$$;
revoke all on function ow_private.check_registration() from public, anon, authenticated;
create trigger ow_check_registration before insert or update of email, email_confirmed_at
on auth.users for each row execute function ow_private.check_registration();

create function ow_private.current_owner() returns uuid
language sql stable security definer set search_path = '' as $$
    select o.user_id from ow_private.owner o
    join auth.users u on u.id = o.user_id and lower(u.email) = o.email
    join auth.sessions s on s.user_id = u.id
    where o.user_id = (select auth.uid())
      and u.email_confirmed_at is not null and u.deleted_at is null and u.is_anonymous is not true
      and (u.banned_until is null or u.banned_until <= now())
      and s.id::text = (select auth.jwt() ->> 'session_id')
      and (s.not_after is null or s.not_after > now()) and s.oauth_client_id is null
$$;
revoke all on function ow_private.current_owner() from public, anon, authenticated;
grant execute on function ow_private.current_owner() to authenticated;

create table public.personal_items (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null default auth.uid() references auth.users(id) on delete restrict,
    kind text not null check (kind in ('note', 'task')),
    title text not null check (char_length(trim(title)) between 1 and 180),
    body text not null default '' check (char_length(body) <= 32000),
    done boolean not null default false,
    starred boolean not null default false,
    due_on date,
    revision bigint not null default 1,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    check (kind = 'task' or (done = false and due_on is null))
);
create index personal_by_owner on public.personal_items (owner_id, updated_at desc, id);
alter table public.personal_items enable row level security;
revoke all on public.personal_items from public, anon, authenticated;
grant select, delete on public.personal_items to authenticated;
grant insert (id,kind,title,body,done,starred,due_on),
      update (title,body,done,starred,due_on) on public.personal_items to authenticated;
create policy owner_items on public.personal_items for all to authenticated
using (owner_id = (select ow_private.current_owner()))
with check (owner_id = (select ow_private.current_owner()));

create function ow_private.bump_revision() returns trigger
language plpgsql security invoker set search_path = '' as $$
begin
    new.revision = old.revision + 1;
    new.updated_at = clock_timestamp();
    return new;
end;
$$;
revoke all on function ow_private.bump_revision() from public, anon, authenticated;
create trigger personal_revision before update on public.personal_items
for each row execute function ow_private.bump_revision();

insert into storage.buckets (id, name, public, file_size_limit)
values ('personal-files', 'personal-files', false, 10485760);

create policy personal_read on storage.objects for select to authenticated using (
    bucket_id = 'personal-files' and owner_id = (select ow_private.current_owner())::text
    and (storage.foldername(name))[1] = (select ow_private.current_owner())::text
);
create policy personal_write on storage.objects for insert to authenticated with check (
    bucket_id = 'personal-files' and owner_id = (select ow_private.current_owner())::text
    and (storage.foldername(name))[1] = (select ow_private.current_owner())::text
    and name ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}--[a-zA-Z0-9_-]{1,360}$'
);
create policy personal_delete on storage.objects for delete to authenticated using (
    bucket_id = 'personal-files' and owner_id = (select ow_private.current_owner())::text
    and (storage.foldername(name))[1] = (select ow_private.current_owner())::text
);

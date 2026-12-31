-- PostgreSQL regex repetition counts are limited to 255.
alter policy personal_write on storage.objects with check (
    bucket_id = 'personal-files' and owner_id = (select ow_private.current_owner())::text
    and (storage.foldername(name))[1] = (select ow_private.current_owner())::text
    and char_length(name) <= 435
    and name ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}--[a-zA-Z0-9_-]+$'
);

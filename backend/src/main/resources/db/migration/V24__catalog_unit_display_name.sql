alter table catalog_unit add column display_name varchar(200);
alter table catalog_unit add constraint ck_catalog_unit_display_name
  check (display_name is null or char_length(trim(display_name)) between 1 and 200);

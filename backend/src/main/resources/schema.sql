create table if not exists app_user (
  id uuid primary key,
  username varchar(254) not null unique,
  display_name varchar(200) not null,
  password_hash varchar(100) not null,
  enabled boolean not null
);

create table if not exists business (
  id uuid primary key,
  name varchar(200) not null
);

create table if not exists branch (
  id uuid primary key,
  business_id uuid not null references business(id),
  name varchar(200) not null
);

create table if not exists app_user_business (
  user_id uuid not null references app_user(id),
  business_id uuid not null references business(id),
  authorization_epoch bigint not null default 0,
  primary key (user_id, business_id)
);

create table if not exists app_user_branch (
  user_id uuid not null references app_user(id),
  branch_id uuid not null references branch(id),
  primary key (user_id, branch_id)
);

create table if not exists access_permission (
  code varchar(120) primary key,
  resource varchar(80) not null,
  action varchar(80) not null,
  risk_level varchar(30) not null,
  sensitivity varchar(30) not null,
  delegation_class varchar(50) not null
);

create table if not exists access_role (
  id uuid primary key,
  business_id uuid not null references business(id),
  name varchar(120) not null,
  active boolean not null,
  version bigint not null,
  unique (business_id, name)
);

create table if not exists access_role_permission (
  role_id uuid not null references access_role(id),
  permission_code varchar(120) not null references access_permission(code),
  primary key (role_id, permission_code)
);

create table if not exists user_role_grant (
  id uuid primary key,
  user_id uuid not null references app_user(id),
  role_id uuid not null references access_role(id),
  scope_kind varchar(20) not null check (scope_kind in ('ORGANIZATION', 'BRANCH')),
  branch_id uuid references branch(id),
  effective_from timestamp with time zone not null,
  effective_to timestamp with time zone,
  revoked_at timestamp with time zone,
  reason varchar(500) not null,
  version bigint not null,
  check ((scope_kind = 'ORGANIZATION' and branch_id is null)
      or (scope_kind = 'BRANCH' and branch_id is not null)),
  check (effective_to is null or effective_to > effective_from)
);

create index if not exists idx_user_role_grant_live
  on user_role_grant(user_id, effective_from, effective_to);

create index if not exists idx_user_role_grant_branch
  on user_role_grant(branch_id, user_id);

create table if not exists browser_session (
  session_id_digest varchar(43) primary key,
  user_id uuid not null references app_user(id),
  csrf_token_digest varchar(43) not null,
  created_at timestamp with time zone not null,
  idle_expires_at timestamp with time zone not null,
  absolute_expires_at timestamp with time zone not null,
  rotated_at timestamp with time zone,
  business_id uuid references business(id),
  active_branch_id uuid references branch(id),
  authorization_epoch bigint not null default 0
);

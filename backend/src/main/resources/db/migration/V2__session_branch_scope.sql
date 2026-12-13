alter table branch add constraint uq_branch_business unique (business_id, id);

alter table browser_session add constraint ck_session_branch_context
  check (active_branch_id is null or business_id is not null);

alter table browser_session add constraint fk_session_branch_business
  foreign key (business_id, active_branch_id) references branch(business_id, id);

create index idx_role_business on access_role(business_id, id);
create index idx_membership_business on app_user_business(business_id, user_id);
create index idx_membership_branch on app_user_branch(branch_id, user_id);
create index idx_grant_role on user_role_grant(role_id, user_id);
create index idx_session_user on browser_session(user_id);
create index idx_session_business on browser_session(business_id, active_branch_id);
create index idx_session_expiry on browser_session(idle_expires_at);
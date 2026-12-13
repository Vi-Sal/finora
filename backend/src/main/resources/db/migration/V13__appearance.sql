-- Finora 2.0: per-user appearance (theme, wallpaper per theme, glass, illustrations, motion).
-- Additive only. Light/dark/system stays in user_preferences.theme, density in
-- user_preferences.dashboard_layout and "hide balances by default" in user_preferences.privacy,
-- so existing clients keep working. A missing row means the defaults below.
create table user_appearance (
 user_id uuid primary key references users(id) on delete cascade,
 theme varchar(24) not null default 'GLACIER' check (theme in ('GLACIER','RETRO_ARCADE')),
 glass_intensity varchar(16) not null default 'BALANCED' check (glass_intensity in ('OFF','SUBTLE','BALANCED','IMMERSIVE')),
 glacier_background varchar(24) not null default 'GLACIER_FLOW'
   check (glacier_background in ('THEME_DEFAULT','GLACIER_FLOW','OCEAN_MIST','MIDNIGHT_WAVES','CRYSTAL_BLOOM','MINIMAL_FROST','SOLID')),
 retro_background varchar(24) not null default 'RETRO_CLASSIC'
   check (retro_background in ('THEME_DEFAULT','RETRO_CLASSIC','BLUE_SKY','COMIC_PAPER','RETRO_MIDNIGHT','MINIMAL_POP','SOLID')),
 illustration_mode varchar(16) not null default 'FULL' check (illustration_mode in ('FULL','MINIMAL','NONE')),
 background_animation varchar(16) not null default 'SYSTEM' check (background_animation in ('ON','OFF','SYSTEM')),
 motion_preference varchar(16) not null default 'SYSTEM' check (motion_preference in ('STANDARD','REDUCED','SYSTEM')),
 sidebar_mode varchar(16) not null default 'REMEMBER' check (sidebar_mode in ('EXPANDED','COLLAPSED','REMEMBER')),
 sidebar_collapsed boolean not null default false,
 version bigint not null default 0,
 updated_at timestamptz not null default now()
);

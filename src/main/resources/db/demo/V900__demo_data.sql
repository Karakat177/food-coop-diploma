-- Demo profile only. All people, companies and prices are made up. Password of every portal account: demo12345
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO users.app_user (id, role, status, display_name, email, password_hash) VALUES
    (1, 'ADMIN',    'ACTIVE',  'Администратор (демо)',     'admin@demo.kz',    crypt('demo12345', gen_salt('bf', 10))),
    (2, 'SUPPLIER', 'ACTIVE',  'Демо Агро Трейд',          'supplier@demo.kz', crypt('demo12345', gen_salt('bf', 10))),
    (3, 'RETAILER', 'ACTIVE',  'Демо Пекарня',             'bakery@demo.kz',   crypt('demo12345', gen_salt('bf', 10))),
    (4, 'SUPPLIER', 'PENDING', 'Новый поставщик (ожидает)', 'pending@demo.kz', crypt('demo12345', gen_salt('bf', 10)));
INSERT INTO users.app_user (id, role, status, display_name, phone, district_id, building, family_size, social_status) VALUES
    (11, 'FAMILY', 'ACTIVE', 'Семья 1 (организатор)', '+77000000001', 1, 'Демо, дом 1', 4, 'NONE'),
    (12, 'FAMILY', 'ACTIVE', 'Семья 2',               '+77000000002', 1, 'Демо, дом 1', 3, 'NONE'),
    (13, 'FAMILY', 'ACTIVE', 'Семья 3',               '+77000000003', 1, 'Демо, дом 1', 2, 'NONE'),
    (14, 'FAMILY', 'ACTIVE', 'Семья 4 (соцстатус)',   '+77000000004', 1, 'Демо, дом 1', 6, 'VERIFIED');
SELECT setval('users.app_user_id_seq', 100);

INSERT INTO catalogue.product (id, supplier_id, supplier_name, name_kk, name_ru, category, unit, ssfp, wholesale_price, min_order_qty, available_qty, retail_reference_price, social_discount_pct, created_at) VALUES
    (1, 2, 'Демо Агро Трейд', 'Бидай ұны, 1-сұрып', 'Мука пшеничная, 1 сорт', 'GRAINS',     'KG', TRUE, 300, 50, 5000, 375, 5, now()),
    (2, 2, 'Демо Агро Трейд', 'Картоп',             'Картофель',              'VEGETABLES', 'KG', TRUE, 180, 30, 3000, 230, 0, now()),
    (3, 2, 'Демо Агро Трейд', 'Күнбағыс майы',      'Масло подсолнечное',     'OILS',       'L',  TRUE, 700, 15, 1000, 860, 0, now());
SELECT setval('catalogue.product_id_seq', 100);
INSERT INTO catalogue.price_tier (product_id, from_qty, price) VALUES (1, 100, 285), (1, 200, 270), (2, 100, 165);

INSERT INTO pools.pickup_point (id, name, address, opening_hours, district_id, responsible_user_id, lat, lon) VALUES
    (1, 'Демо-точка, дом 1', 'Астана, р-н Есиль, демо-адрес 1', '18:00–21:00', 1, NULL, 51.1280, 71.4300),
    (2, 'Демо-пекарня',      'Астана, р-н Есиль, демо-адрес 2', '09:00–20:00', 1, 3,    51.1320, 71.4360);
SELECT setval('pools.pickup_point_id_seq', 100);

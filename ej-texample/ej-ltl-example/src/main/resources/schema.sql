create table example_order
(
    order_id varchar(80) primary key,
    sku varchar(80) not null
);

create table example_order_projection
(
    msg_id varchar(255) primary key,
    order_id varchar(80) not null,
    sku varchar(80) not null
);

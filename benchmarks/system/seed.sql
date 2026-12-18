USE group_buy_market_goods;
SET @t=UNIX_TIMESTAMP();
INSERT INTO activity SELECT id,id,'压测团',@t-600,@t+86400,2,1,NULL,NULL,@t FROM spu WHERE id<=100;
INSERT INTO activity_item SELECT spu_id,id,8900,@t FROM sku WHERE spu_id<=100;
INSERT INTO group_buy_market_inventory.t_sku_stock
 SELECT id,IF(spu_id=301,50,100000),IF(spu_id=301,50,100000),0,0,0,@t,@t FROM sku WHERE spu_id<=301;
INSERT INTO group_buy_market_inventory.t_activity_quota
 SELECT spu_id,id,100000,100000,0,0,@t,@t FROM sku WHERE spu_id<=100;
INSERT INTO group_buy_market_user.t_user(id,public_user_id,phone,nickname)
 SELECT id,MD5(CONCAT('bench',id)),CONCAT('138',LPAD(id,8,'0')),'压测用户' FROM spu WHERE id<=30000;
INSERT INTO group_buy_market_user.t_address(id,user_id,receiver_name,receiver_phone,province,city,district,detail_address,is_default)
 SELECT id,id,nickname,phone,'北京','北京','海淀','虚拟地址',1 FROM group_buy_market_user.t_user;
INSERT INTO group_buy_market_marketing.coupon_template
 SELECT id,id,500,'FIXED_RANGE',(@t-60)*1000,(@t+86400)*1000,NULL,1000,300,1,'ACTIVE',0,@t*1000,@t*1000 FROM spu WHERE id<=100;
INSERT INTO group_buy_market_marketing.user_coupon
 (user_coupon_id,template_id,user_id,spu_id,discount_amount_snapshot,status,received_at,valid_from,valid_until,create_time,update_time)
 SELECT id,MOD(id,100)+1,id,MOD(id,100)+1,500,'AVAILABLE',@t*1000,(@t-60)*1000,(@t+86400)*1000,@t*1000,@t*1000 FROM spu WHERE id<=30000;
UPDATE group_buy_market_user.t_id_segment SET max_id=1000000;
UPDATE group_buy_market_marketing.t_id_segment SET max_id=1000000;
UPDATE group_buy_market_goods.t_id_segment SET max_id=1000000;

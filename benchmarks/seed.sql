SET NAMES utf8mb4;
CREATE TABLE d (x int primary key);
INSERT INTO d VALUES (0),(1),(2),(3),(4),(5),(6),(7),(8),(9);
INSERT INTO spu
SELECT n,concat('运动鞋-',n),'shoe.webp',json_array('a.webp','b.webp'),json_array('detail.webp'),json_array('跑步'),1,1,1
FROM (SELECT 1+a.x+10*b.x+100*c.x+1000*e.x+10000*f.x AS n FROM d a CROSS JOIN d b CROSS JOIN d c CROSS JOIN d e CROSS JOIN d f) seq ORDER BY n;
INSERT INTO spu_spec_key SELECT id,id,'颜色',0,1,1,1 FROM spu;
INSERT INTO spu_spec_value SELECT id*2+x,id,id,if(x=0,'蓝','白'),null,x,1,1 FROM spu CROSS JOIN d WHERE x<2 ORDER BY id*2+x;
INSERT INTO sku SELECT id*2+x,id,json_array(json_object('specKeyId',id,'specName','颜色','specValueId',id*2+x,'specValue',if(x=0,'蓝','白'))),
concat(id,':',id*2+x),9900+x*100,'sku.webp',1,1,1 FROM spu CROSS JOIN d WHERE x<2 ORDER BY id*2+x;
DROP TABLE d;

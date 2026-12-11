-- Modified for InterviewPrepBay public baseline: private seed data omitted.
-- 初始化类目
insert into `category` (`id`, `category_name`, `status`, `deleted`)
values ('1', '后端', '1', '0'),
       ('2', '前端', '1', '0'),
       ('3', '大数据', '1', '0'),
       ('4', 'Android', '1', '0'),
       ('5', 'IOS', '1', '0'),
       ('6', '人工智能', '1', '0'),
       ('7', '开发工具', '1', '0'),
       ('8', '代码人生', '1', '0'),
       ('9', '阅读', '1', '0');


-- 初始化标签
insert into `tag` (`id`, `tag_name`, `tag_type`, `category_id`, `status`, `deleted`)
values ('1', 'Java', '1', '1', '1', '0'),
       ('2', 'Go', '1', '1', '1', '0'),
       ('3', '算法', '1', '1', '1', '0'),
       ('4', 'Python', '1', '1', '1', '0'),
       ('5', 'Spring Boot', '1', '1', '1', '0'),
       ('6', '面试', '1', '1', '1', '0'),
       ('7', 'MySQL', '1', '1', '1', '0'),
       ('8', '数据库', '1', '1', '1', '0'),
       ('9', 'Spring', '1', '1', '1', '0'),
       ('10', '架构', '1', '1', '1', '0'),
       ('11', 'LeetCode', '1', '1', '1', '0'),
       ('12', 'Redis', '1', '1', '1', '0'),
       ('13', '前端', '1', '1', '1', '0'),
       ('14', 'Linux', '1', '1', '1', '0'),
       ('15', 'JavaScript', '1', '2', '1', '0'),
       ('16', 'Vue.js', '1', '2', '1', '0'),
       ('17', 'React.js', '1', '2', '1', '0'),
       ('18', 'CSS', '1', '2', '1', '0'),
       ('19', '面试', '1', '2', '1', '0'),
       ('20', 'TypeScript', '1', '2', '1', '0'),
       ('21', '后端', '1', '2', '1', '0'),
       ('22', 'Node.js', '1', '2', '1', '0'),
       ('23', '前端框架', '1', '2', '1', '0'),
       ('24', '算法', '1', '2', '1', '0'),
       ('25', 'Webpack', '1', '2', '1', '0'),
       ('26', '架构', '1', '2', '1', '0'),
       ('27', '微信小程序', '1', '2', '1', '0'),
       ('28', 'GitHub', '1', '2', '1', '0'),
       ('29', 'Kotlin', '1', '4', '1', '0'),
       ('30', 'Flutter', '1', '4', '1', '0'),
       ('31', '前端', '1', '4', '1', '0'),
       ('32', 'Java', '1', '4', '1', '0'),
       ('33', 'Android Jetpack', '1', '4', '1', '0'),
       ('34', 'APP', '1', '4', '1', '0'),
       ('35', 'Android Studio', '1', '4', '1', '0'),
       ('36', '源码', '1', '4', '1', '0'),
       ('37', '性能优化', '1', '4', '1', '0'),
       ('38', '面试', '1', '4', '1', '0'),
       ('39', '架构', '1', '4', '1', '0'),
       ('40', 'gradle', '1', '4', '1', '0'),
       ('41', '程序员', '1', '4', '1', '0'),
       ('42', 'Swift', '1', '5', '1', '0'),
       ('43', 'SwiftUI', '1', '5', '1', '0'),
       ('44', 'Flutter', '1', '5', '1', '0'),
       ('45', '算法', '1', '5', '1', '0'),
       ('46', '前端', '1', '5', '1', '0'),
       ('47', 'LeetCode', '1', '5', '1', '0'),
       ('48', 'Xcode', '1', '5', '1', '0'),
       ('49', 'Objective-C', '1', '5', '1', '0'),
       ('50', 'Mac', '1', '5', '1', '0'),
       ('51', 'WWDC', '1', '5', '1', '0'),
       ('52', '计算机视觉', '1', '5', '1', '0'),
       ('53', 'Apple', '1', '5', '1', '0'),
       ('54', '音视频开发', '1', '5', '1', '0'),
       ('55', '深度学习', '1', '6', '1', '0'),
       ('56', '算法', '1', '6', '1', '0'),
       ('57', '机器学习', '1', '6', '1', '0'),
       ('58', 'Python', '1', '6', '1', '0'),
       ('59', '后端', '1', '6', '1', '0'),
       ('60', '计算机视觉', '1', '6', '1', '0'),
       ('61', 'PyTorch', '1', '6', '1', '0'),
       ('62', 'NLP', '1', '6', '1', '0'),
       ('63', '数据分析', '1', '6', '1', '0'),
       ('64', '神经网络', '1', '6', '1', '0'),
       ('65', 'TensorFlow', '1', '6', '1', '0'),
       ('66', '数据可视化', '1', '6', '1', '0'),
       ('67', '程序员', '1', '6', '1', '0'),
       ('68', '数据挖掘', '1', '6', '1', '0'),
       ('69', '后端', '1', '7', '1', '0'),
       ('70', '前端', '1', '7', '1', '0'),
       ('71', '开源', '1', '7', '1', '0'),
       ('72', 'Git', '1', '7', '1', '0'),
       ('73', 'GitHub', '1', '7', '1', '0'),
       ('74', 'Linux', '1', '7', '1', '0'),
       ('75', '测试', '1', '7', '1', '0'),
       ('76', 'Python', '1', '7', '1', '0'),
       ('77', '数据库', '1', '7', '1', '0'),
       ('78', '设计', '1', '7', '1', '0'),
       ('79', '程序员', '1', '7', '1', '0'),
       ('80', 'JavaScript', '1', '7', '1', '0'),
       ('81', 'Unity3D', '1', '7', '1', '0'),
       ('82', 'Rust', '1', '7', '1', '0'),
       ('83', '大数据', '1', '7', '1', '0'),
       ('84', '程序员', '1', '8', '1', '0'),
       ('85', '前端', '1', '8', '1', '0'),
       ('86', '后端', '1', '8', '1', '0'),
       ('87', '算法', '1', '8', '1', '0'),
       ('88', 'JavaScript', '1', '8', '1', '0'),
       ('89', 'Java', '1', '8', '1', '0'),
       ('90', 'Python', '1', '8', '1', '0'),
       ('91', '架构', '1', '8', '1', '0'),
       ('92', '开源', '1', '8', '1', '0'),
       ('93', '面试', '1', '8', '1', '0'),
       ('94', '年终总结', '1', '8', '1', '0'),
       ('95', '大数据', '1', '8', '1', '0'),
       ('96', 'Linux', '1', '8', '1', '0'),
       ('97', '数据结构', '1', '8', '1', '0'),
       ('98', 'GitHub', '1', '8', '1', '0'),
       ('99', '云原生', '1', '9', '1', '0'),
       ('100', '笔记', '1', '9', '1', '0'),
       ('101', '程序员', '1', '9', '1', '0'),
       ('102', '前端', '1', '9', '1', '0'),
       ('103', '后端', '1', '9', '1', '0'),
       ('104', 'Serverless', '1', '9', '1', '0'),
       ('105', '开源', '1', '9', '1', '0'),
       ('106', '容器', '1', '9', '1', '0'),
       ('107', '微服务', '1', '9', '1', '0'),
       ('108', 'Java', '1', '9', '1', '0'),
       ('109', '产品', '1', '9', '1', '0'),
       ('110', '产品经理', '1', '9', '1', '0'),
       ('111', '算法', '1', '9', '1', '0'),
       ('112', 'RocketMQ', '1', '9', '1', '0'),
       ('113', '深度学习', '1', '9', '1', '0'),
       ('114', 'sqlite', '1', '3', '1', '0'),
       ('115', 'sql', '1', '3', '1', '0'),
       ('116', 'spark', '1', '3', '1', '0'),
       ('117', 'hive', '1', '3', '1', '0'),
       ('118', 'hbase', '1', '3', '1', '0'),
       ('119', 'hdfs', '1', '3', '1', '0'),
       ('120', 'redis', '1', '3', '1', '0'),
       ('121', 'hadoop', '1', '3', '1', '0'),
       ('122', 'rabbitmq', '1', '3', '1', '0'),
       ('123', 'postgresql', '1', '3', '1', '0'),
       ('124', '数据库', '1', '3', '1', '0'),
       ('125', '数据仓库', '1', '3', '1', '0'),
       ('126', '大数据', '1', '3', '1', '0'),
       ('127', 'oracle', '1', '3', '1', '0'),
       ('128', 'flink', '1', '3', '1', '0'),
       ('129', 'nosql', '1', '3', '1', '0'),
       ('130', 'mysql', '1', '3', '1', '0'),
       ('131', 'eureka', '1', '3', '1', '0'),
       ('132', 'mongodb', '1', '3', '1', '0'),
       ('133', 'zookeeper', '1', '3', '1', '0'),
       ('134', 'elasticsearch', '1', '3', '1', '0'),
       ('135', 'kafka', '1', '3', '1', '0'),
       ('136', 'json', '1', '3', '1', '0');
-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.

-- Published baseline omits upstream demo or operator data.




-- 通用字典数据
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ConfigType','1','首页Banner',1);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ConfigType','2','侧边Banner',2);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ConfigType','3','广告Banner',3);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ConfigType','4','公告',4);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ConfigType','5','教程',5);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ConfigType','6','电子书',6);

insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('PushStatus','0','未发布',1);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('PushStatus','1','已发布',2);

insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ArticleTag','1','热门',1);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ArticleTag','2','官方',2);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ArticleTag','3','推荐',3);

insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ArticleSource','1','转载',1);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ArticleSource','2','原创',2);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ArticleSource','3','翻译',3);

insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('OfficalStatus','0','非官方',1);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('OfficalStatus','1','官方',2);

insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ToppingStatus','0','不置顶',1);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('ToppingStatus','1','置顶',2);

insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('CreamStatus','0','不加精',1);
insert into dict_common(`type_code`,`dict_code`,`dict_desc`,`sort_no`) values('CreamStatus','1','加精',2);
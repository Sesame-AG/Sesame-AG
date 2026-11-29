package io.github.aoguai.sesameag.util

/**
 * 默认黑名单列表（包含常见无法完成、暂无稳定 RPC 或长期仅支持手动完成的任务）
 */

private val sesameCreditDefaultBlacklist =
    setOf(
        // 芝麻信用 / 芝麻粒
        "zml_zijie_toutiaozhuduan_sanfang", // 今日头条唤端任务，缺少稳定完成RPC闭环
        "zml_diantao_renwu_sanfang",
        "zml_eduka_renwu",
        "zml_zfbfeizhu_xiadan_sanfang",
        "AP18365439", // 芝麻树 ORDER 任务，需真实下单支付
        "zml_mybx_xiadan_erfang",
        "zml_check_in_subscribe_task", // joinActivity 返回 PROMISE_TEMPLATE_NOT_EXIST
        "zml_set_home_task", // joinActivity 返回 PROMISE_TEMPLATE_NOT_EXIST
        "玩游戏赢最高8888元红包", // 动态taskId每期变化，需游戏内事件，ILLEGAL_ARGUMENT promiseActivityExtCheck
        "AP17379724", // 芝麻树租绿任务，rentGreenTaskFinish 返回 20020012
        "zml_zmzl_xdrw_erfang", // pushActivity 返回 ILLEGAL_ARGUMENT，需真实租赁下单
        "zml_zfbhs_zhuanhua_erfang", // 旧衣回收任务的 pushActivity 被 promiseActivityExtCheck 明确拒绝
        "zml_tbbbnc_shifei_sanfang", // pushActivity 返回 ILLEGAL_ARGUMENT，需真实淘宝行为
        "zmxy_zml_wannengxiaozujian", // pushActivity 返回 ILLEGAL_ARGUMENT，需真实桌面组件行为
        "zml_longjizhicheng_renwu", // pushActivity 返回 promiseActivityExtCheck 非法，需游戏内任务事件
        "zml_zcylt_chongzhi", // 需要真实充值
    )

private val sesameAlchemyDefaultBlacklist =
    setOf(
        // 芝麻炼金
        "hjwf_zcylt_zhuanhua",
        "hjwf_eduka_renwu",
        "alchemy_check_in_subscribe_task", // joinActivity 返回 PROMISE_TEMPLATE_NOT_EXIST
        "zm_1Dufr06Z_C902HUcd", // 生活记录 pushActivity 明确拒绝，taskFeedback 后任务仍未完成
        "hjwf_zcylt_chongzhi", // 真实充值不能由pushActivity完成，返回ILLEGAL_ARGUMENT
        "玩游戏赢最高8888元红包", // 动态taskId每期变化，需游戏内事件，ILLEGAL_ARGUMENT promiseActivityExtCheck
    )

private val orchardDefaultBlacklist =
    setOf(
        // 芭芭农场
        "ZHUFANG3IN1", // 添加农场小组件并访问
        "12173", // 买好货
        "104283", // “抢”农货得120000肥料，需要真实下单
        "TOUTIAO|逛一逛今日头条", // 精确匹配旧今日头条任务，避免误伤趣头条任务
        "ORCHARD_NORMAL_JIUYIHUISHOU_VISIT", // 旧衣服回收
        "ORCHARD_NORMAL_SHOUJISHUMAHUISHOU", // 数码回收
        "ORCHARD_NORMAL_AQ_XIAZAI", // 下载蚂蚁阿福看健康攻略
        "ncflzhrw51", // 去游戏中心抢金条：不支持rpc调用
        "ANTFARM_ORCHARD_NORMAL_YITAO", // 逛一逛一淘
        "ORCHARD_NCLY_ZH_JHWG_V3",
        "ORCHARD_NORMAL_NCLY_SJWY",
        "ORCHARD_NCLY_ZH_WGDS",
        "ORCHARD_NCLY_ZH_SC33T_fb",
        "ORCHARD_NCLY_ZH_BWXRK_V3", // 主线通关任务，finishTask 明确返回 400000040
        "ORCHARD_NCLY_ZH_TMXZ", // 副本任务，finishTask 明确返回 400000040
        "ORCHARD_NCLY_ZH_XWDSH_fb", // 合成任务，finishTask 明确返回 400000040
        "ORCHARD_NCLY_ZH_KGZJ_fb", // 合成任务，finishTask 明确返回 400000040
        "ORCHARD_NORMAL_KUAISHOU_MAX", // 跨应用访问，当前 finishTask 返回 400000040
        "ORCHARD_NORMAL_AQ_FANGWEN_NEW", // 阿福所属访问，当前 finishTask 返回 400000040
        "ORCHARD_NORMAL_JIEBEI_CGCKJBED", // 借呗所属业务，当前 finishTask 返回 400000040
        "ORCHARD_NCLY_CHARGE1_LMCT",
        "ORCHARD_NCLY_GAME_CHARGE0|任意充值得100000肥", // finishTask 返回 400000040，不支持rpc调用
        "CHOUCHOULE_GAME_WDHYSJ_CHARGE", // 需真实充值，finishDrawTask 返回 400000040
        "ORCHARD_NORMAL_GAODE_VISIT|去高德发表真实评价", // finishTask 返回 400000040，不支持rpc调用
        "ORCHARD_NORMAL_TAOBAO26_618|去淘金币赢20亿", // 不支持rpc调用，缺少稳定完成RPC闭环
        "ORCHARD_NORMAL_BAIDU_DUO", // 去百度浏览资讯
        "ORCHARD_NORMAL_XIANXIAZHIFU100", // 到店支付1笔得100肥
        "ANTFARM_ORCHARD_P2P_SHARER", // 分享给好友
        "ORCHARD_TEAM_SPREAD_PERSON", // 合种/帮帮种多人施肥
        "ORCHARD_HELP_TEAM_MEMBER_COUNT", // 帮帮种组队
        "NTFARM_ORCHARD_NORMAL_FQHB_NEW1", // 去天猫攒福气兑红包
        "点击立得，最高3500肥",
        "分享给好友",
        "合种/帮帮种多人施肥",
        "帮帮种组队",
        "去天猫攒福气兑红包",
    )

private val goldenBeanDefaultBlacklist =
    setOf(
        "GOLDEN_BEAN_MASTER_TASK:TEST_PUSH_SUBSCRIBE", // 订阅依赖真实用户确认
        "GOLDEN_BEAN_MASTER_TASK:FORTUNE_DRAW_KUAISHOU_PLUS", // 服务端明确返回400000040，不支持RPC完成
        "GOLDEN_BEAN_MASTER_TASK:GOLDEN_BEAN_TASK_ZHUHUDNG", // 服务端明确返回400000040，不支持RPC完成
        "GOLDEN_BEAN_MASTER_TASK:GOLDEN_BEAN_TASK_XIANSHANGZHIFU", // 线上支付
        "GOLDEN_BEAN_MASTER_TASK:GOLDEN_BEAN_TASK_XIANXIAZHIFU", // 线下支付
        "GOLDEN_BEAN_MASTER_TASK:GOLDEN_BEAN_TASK_YUEBAO", // 余额宝真实业务动作
    )

private val farmDefaultBlacklist =
    setOf(
        // 蚂蚁庄园
        "HEART_DONATION_ADVANCED_FOOD_V2", // 茉莉雪梨卷任务
        "HEART_DONATE", // 爱心捐赠
        "MYZY_pay_rcccl_jhwg", // 游戏充值得10次抽抽乐机会，需真实支付
        "MYZY_pay_IPccl_jhwg", // 游戏充值得10次抽抽乐机会，需真实支付
        "MYZY_pay_rcccl_fkssj", // 游戏充值并消费，需真实支付
        "MYZY_pay_IPccl_fkssj", // 游戏充值并消费，需真实支付
        "MYZY_pay_xjsl_yblb", // 游戏充值任务，需真实支付
        "AI_KITCHEN_PAY_YBLB", // 游戏充值任务，需真实支付
        "antfarm_pay_task_wdhysj_ccl", // 游戏充值得10次抽抽乐机会，需真实支付
        "ipccl_pay_ah_wdhy_ahsj_1y_ah", // 游戏充值得10次抽抽乐机会，需真实支付
        "20251118_chouchoulechoukuan2|伸出援手，点亮希望", // 装扮抽抽乐公益捐赠任务
        "innerAction:DONATION", // 装扮抽抽乐公益捐赠任务动作
        "categorizationSecondLevel:Public_Welfare_Behavior", // 装扮抽抽乐公益行为分类
        "categorizationThirdLevel:Public_Welfare_Behavior", // 装扮抽抽乐公益行为分类
        "desc:单笔捐赠", // 装扮抽抽乐捐赠换机会任务描述
        "targetUrl:donationSubject", // 装扮抽抽乐公益捐赠专题页
        "SHANGOU_xiadan", // 逛闪购外卖1元起吃
        "LSHS_xiadan_202509", // 完成1笔旧衣回收，需要真实回收订单
        "OFFLINE_PAY", // 到店付款
        "ONLINE_PAY", // 线上支付
        "HUABEI_MAP_180", // 用花呗完成一笔支付
        "茉莉雪梨卷任务",
        "爱心捐赠（每天2次）",
        "逛闪购外卖1元起吃",
        "到店付款",
        "线上支付",
    )

private val oceanDefaultBlacklist =
    setOf(
        "BWXRK_QDRW_HAIYANG",
        "AIFISH_ZHUANHUA_MHXCZ", // aiFishFinishTask 返回 400000040，当前任务类型不支持
        "FKSSJ_QDRW_AIFISH", // 游戏签到所属动作未接通，aiFishFinishTask 返回 400000040
    )

private val forestDefaultBlacklist =
    setOf(
        // 蚂蚁森林
        "ANTFOREST_2021004173661702_ST_XR", // 常规招募3次，finishTaskopengreen 返回 400000040
        "ENERGY_XUANJIAO_huanbaobei环保杯",
        "ENERGY_XUANJIAO_zhiyinshui直饮水",
        "ENERGY_XUANJIAO_dianzibaodan电子保单",
        "ENERGY_XUANJIAO_gongjiaochuxing公交出行",
        "ENERGY_XUANJIAO_lvsejiazhuang绿色家装",
        "ENERGY_XUANJIAO_shenghuojiaofei生活缴费",
        "ENERGY_XUANJIAO_lvsezhengwu绿色政务",
        "ENERGY_XUANJIAO_saomagoupiao扫码购票",
        "ENERGY_XUANJIAO_lvseruzhu绿色入住",
        "ENERGY_XUANJIAO_tingchejiaofei停车缴费",
        "ENERGY_XUANJIAO_lvsehuishou绿色回收",
        "ENERGY_XUANJIAO_xinyongzhu信用住",
        "ENERGY_XUANJIAO_wangshangjijian网上寄件",
        "ENERGY_XUANJIAO_gongxiangdanche共享单车",
        "ENERGY_XUANJIAO_gongxiangzulin共享租赁",
        "ENERGY_XUANJIAO_gongxianchongdianbao共享充电宝",
        "ENERGY_XUANJIAO_lvseyinhang绿色银行",
        "ENERGY_XUANJIAO_dianzizhangdan电子账单",
        "ENERGY_XUANJIAO_faxianlvseshenhuo探动植物",
        "ENERGY_XUANJIAO_lvsebaozhuang绿色包装",
        "ENERGY_XUANJIAO_etcjiaofei",
        "ENERGY_XUANJIAO_linqishipin临期食品",
        "ENERGY_XUANJIAO_lvsechexian绿色车险",
        "ENERGY_XUANJIAO_lvsewaimai绿色外卖",
        "ENERGY_XUANJIAO_xinnengyuanzuche新能源租车",
        "ENERGY_XUANJIAO_wuzhihuayuedu无纸化阅读",
        "ENERGY_XUANJIAO_tushujieyue图书借阅",
        "ENERGY_XUANJIAO_cheliangtingshi车辆停驶",
        "ENERGY_XUANJIAO_lvsefeixing绿色飞行",
        "ENERGY_XUANJIAO_dianzixiaopiao电子小票",
        "ENERGY_XUANJIAO_xianshanghuankuan线上还款",
        "ENERGY_XUANJIAO_saomadiandan扫码点单",
        "ENERGY_XUANJIAO_lvseyiliao绿色医疗",
        "ZHRW_AQapp_202512去蚂蚁阿福健康问答",
        "ENERGY_XUANJIAO_xianxiazhifu线下支付",
        "ENERGY_XUANJIAO_dianzifapiao电子发票",
        "ENERGY_XUANJIAO_huanbaojiansu环保减塑",
        "widget_100g_202509添加组件及时收能量",
        "ENERGY_XUANJIAO_wanggouhuochepiao网购火车票",
        "ENERGY_XUANJIAO_xingzou行走",
        "ENERGY_XUANJIAO_wangluogoupiao网络购票",
        "SHARETASK_NEW邀请1位好友助力",
        "ENERGY_XUANJIAO_lvsechangguan绿色场馆",
        "ENERGY_XUANJIAO_daxinnengyuanche打新能源车",
        "ENERGY_XUANJIAO_guojituishui国际退税",
        "ENERGY_XUANJIAO_dianzijiayou电子加油",
        "ENERGY_XUANJIAO_lvsejiadian绿色家电",
        "ENERGY_XUANJIAO_gonggongchongdianzhuang公共充电桩",
        "ENERGY_XUANJIAO_lvsebangong绿色办公",
        "ENERGY_XUANJIAO_ditiechuxing地铁出行",
        "ENERGY_XUANJIAO_guangpanxingdong光盘行动",
        "ENERGY_XUANJIAO_dianzizhifu电子支付",
        "LSHS_huisho20_202508", // 完成旧衣回收得能量
        "YUSHU_202511", // 单种榆树，年年有榆
        "KTKZ_YS202511", // 一起组团种榆树
        "FOREST_NORMAL_DRAW_YYDWLXQ_ZH", // finishTaskopengreen 返回 400000040
        "FOREST_ACTIVITY_DRAW_ZHXF_ZHWUFU", // finishTaskopengreen 返回 400000040
        "FOREST_ACTIVITY_DRAW_ZCYLT_ZHWUFU",
        "FOREST_NORMAL_DRAW_SHARE", // 森林抽抽乐分享任务
        "FOREST_ACTIVITY_DRAW_SHARE", // 森林抽抽乐活动分享任务
        "MHXCZ_RYCZ_HDCCL|玩梦幻消除战充值任意金额", // 森林抽抽乐充值任务，缺少稳定完成RPC闭环
        "RYCZ", // 森林抽抽乐充值类任务前缀，缺少稳定完成RPC闭环
        "SYH_51HLZ_zhuanhua202604", // 【抢金条】完成游戏任务：不支持rpc调用
        "GYG_AQapp_202511|去蚂蚁阿福揭秘真相", // 不支持rpc调用，缺少稳定完成RPC闭环
        "GYG_TAOBAOzhibo_202606|去淘宝花花乐领红包", // 不支持rpc调用，缺少稳定完成RPC闭环
        "开宝箱", // 森林抽抽乐宝箱类任务不在本流程处理
        "抢金条", // 森林抽抽乐游戏类任务暂无稳定RPC闭环
        "去会员抢演唱会门票", // 活动已完结
        "FOREST_PLAYGROUND_RECHARGE", // 森林乐园充值类任务，缺少稳定完成闭环
        "FOREST_PLAYGROUND_GAME_PASS", // 森林乐园通关类任务，缺少稳定完成闭环
        "充值任意金额",
    )

private val forestPatrolDefaultBlacklist =
    setOf(
        "XIANYU", // 当前任务完成接口明确返回400000040，不支持RPC调用
    )

private val stallDefaultBlacklist =
    setOf(
        // 蚂蚁新村
        "ANTSTALL_NORMAL_DAILY_DONATE_COUNT|助力就业岗位",
        "ANTSTALL_TASK_xcjmjyjuankuan2026|帮乡村姐妹家乡就业",
        "ANTSTALL_TASK_kuaishouhuanduan|去快手逛一逛",
        "ANTSTALL_P2P_DAILY_SHARER|邀请好友助力",
    )

private val yuebaoDefaultBlacklist =
    setOf(
        // 余额宝
        "添加余额宝小组件",
        "让余额宝自动赚更多",
        "去余额宝攒一笔钱",
        "去天天秒杀下1单",
        "攒入一笔余额宝",
        "开通余额宝",
        "余额宝组件",
    )

private val goldTicketDefaultBlacklist = emptySet<String>()

private val greenFinanceDefaultBlacklist = emptySet<String>()

private val dodoDefaultBlacklist =
    setOf(
        "widget_202604|惊喜任务：添加森林组件", // 缺少稳定完成RPC闭环
    )

private val memberDefaultBlacklist =
    setOf(
        // 会员
        "SYH_RTB_SHOW_TASK_INDEX_1",
        "逛淘宝签到领现金",
        "逛一逛淘宝芭芭农场",
        "逛百度天天领现金",
        "逛一逛快手",
        "逛淘宝特价版",
        "逛一逛一淘APP",
        "逛百度极速版领钱",
        "邀请好友签到领积分",
        "每天逛逛蚂蚁阿福",
        "1分钱起囤奶茶咖啡",
        "逛一逛大众点评",
        "逛一逛淘金币频道",
        "逛美团刷视频领现金",
        "逛一逛抖音极速版",
        "SYH_RTB_SHOW_TASK_INDEX_2|去签名设计", // 304/TASK_NOT_FINISHED
        "JYMJFTE_TASK", // 商家真实业务/外跳任务
        "TJZMZJ_TASK",
        "营业执照",
        "2021003194690149#hlxxx_game_yeshi_3#2",
        "2021003183618061#wpjz_game_pass_every_1#5",
        "2021004163612073#tssl_game_shenlong_every_1#1",
        "2060170000365084#kxxxl_game_pass_every_1#25",
        "2060170000380982#mhxcz_game_zhuangxiu_every_1#8",
        "2021005124694002#xgtsjrwj_game_denghuo_task_1#1",
    )

private val insuredDefaultBlacklist =
    setOf(
        "AP1835211|逛一逛冲鸭",
        "AP17356765|查看借呗额度得保障金2元", // 需真实业务行为，缺少稳定完成RPC闭环
        "AP13341733|体验稳稳涨收益好品", // 需真实业务行为，缺少稳定完成RPC闭环
        "AP19282085|0元体验热门健康保障", // 需真实投保行为，缺少稳定完成RPC闭环
        "AP16253999|0元体验最高百万重疾保障", // 需真实投保行为，缺少稳定完成RPC闭环
        "AP16363304", // AE13140290000201：不是用户触发类，不能直接send完成退休测评
    )

private val youthPrivilegeDefaultBlacklist =
    setOf(
        "AP17294013",   // “添加到首页”
        "AP10295780", // taskComplete 返回 TASK_OPERATE_ERROR，retryable=false
    )

private val sportsDefaultBlacklist =
    setOf(
        // 运动
        "AP19300602",
        "AP11258305", // 医疗健康添加首页任务
        "STEP_STETLEMENT_TASK", // 步数满1000
        "DURATION_STETLEMENT_TASK", // 锻炼30分钟
        // 签名/设计类广告任务：finishAdTask 返回 304/TASK_NOT_FINISHED
        "AP17300472",
        "AP14300572",
        "AP18300607",
        "AP13300544",
        "AP19300555",
        "AP18300546",
        "AP10300545",
        "AP16300608",
        "AP12300554",
        "AP13300501",
        "AP16300571",
    )

private val myBankWelfareDefaultBlacklist =
    setOf(
        "AP12377633", // 绑卡事件任务，通用send返回10000005，需真实绑卡行为
        "AP12341521", // 查看借呗额度：需真实授信业务行为
        "AP18353629", // 办理全国大流量卡：需真实办理业务
        "AP12333795", // 完成1笔借呗支用：需真实借款支用行为
        "AP18374962", // 领取网商贷备用金：事件规则明确拒绝通用send（10000005）
        "AP19360653",
        "AP17360654", // 免费查询ETC办理资格
    )

val DEFAULT_BLACKLIST: Map<String, Set<String>> =
    mapOf(
        "芝麻信用" to sesameCreditDefaultBlacklist,
        "芝麻炼金" to sesameAlchemyDefaultBlacklist,
        "芭芭农场" to orchardDefaultBlacklist,
        "金豆夺宝" to goldenBeanDefaultBlacklist,
        "蚂蚁庄园" to farmDefaultBlacklist,
        "神奇海洋" to oceanDefaultBlacklist,
        "蚂蚁森林" to forestDefaultBlacklist,
        "保护地巡护" to forestPatrolDefaultBlacklist,
        "余额宝" to yuebaoDefaultBlacklist,
        "黄金票" to goldTicketDefaultBlacklist,
        "绿色经营" to greenFinanceDefaultBlacklist,
        "会员" to memberDefaultBlacklist,
        "蚂蚁保" to insuredDefaultBlacklist,
        "青春特权" to youthPrivilegeDefaultBlacklist,
        "运动" to sportsDefaultBlacklist,
        "网商银行" to myBankWelfareDefaultBlacklist,
        "神奇物种" to dodoDefaultBlacklist,
        "蚂蚁新村" to stallDefaultBlacklist,
    )

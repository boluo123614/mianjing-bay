// Modified for the InterviewPrepBay public baseline.
package com.github.paicoding.forum.service;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * @author YiHui
 * @date 2022/7/6
 */
@Configuration         //告诉 Spring：这是一个提供配置的类
// 先注册业务 Mapper 扫描，避免 MyBatis-Plus 回退到扫描启动类所在的 web 包。
@AutoConfigureBefore(MybatisPlusAutoConfiguration.class)
@ComponentScan("com.github.paicoding.forum.service")
@MapperScan(basePackages = {
        "com.github.paicoding.forum.service.article.repository.mapper",
        "com.github.paicoding.forum.service.user.repository.mapper",
        "com.github.paicoding.forum.service.comment.repository.mapper",
        "com.github.paicoding.forum.service.config.repository.mapper",
        "com.github.paicoding.forum.service.statistics.repository.mapper",
        "com.github.paicoding.forum.service.notify.repository.mapper",
        "com.github.paicoding.forum.service.shortlink.repository.mapper",
        "com.github.paicoding.forum.service.image.repository.mapper",
})
public class ServiceAutoConfig {


}

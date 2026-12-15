// Modified for the InterviewPrepBay public baseline.
package mianjingbay.forum.service;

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
@ComponentScan("mianjingbay.forum.service")
@MapperScan(basePackages = {
        "mianjingbay.forum.service.article.repository.mapper",
        "mianjingbay.forum.service.user.repository.mapper",
        "mianjingbay.forum.service.comment.repository.mapper",
        "mianjingbay.forum.service.config.repository.mapper",
        "mianjingbay.forum.service.statistics.repository.mapper",
        "mianjingbay.forum.service.notify.repository.mapper",
        "mianjingbay.forum.service.shortlink.repository.mapper",
        "mianjingbay.forum.service.image.repository.mapper",
        "mianjingbay.forum.service.experience.repository.mapper",
})
public class ServiceAutoConfig {


}

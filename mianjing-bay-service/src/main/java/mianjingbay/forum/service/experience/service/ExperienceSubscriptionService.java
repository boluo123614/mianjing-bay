package mianjingbay.forum.service.experience.service;

import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.ExperienceSubscriptionDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceSubscriptionReq;
import mianjingbay.forum.service.experience.repository.entity.CompanyDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceSubscriptionDO;
import mianjingbay.forum.service.experience.repository.entity.JobPositionDO;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceSubscriptionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class ExperienceSubscriptionService {
    private final ExperienceSubscriptionMapper mapper;
    private final CompanyService companyService;
    private final JobPositionService jobPositionService;

    public ExperienceSubscriptionService(ExperienceSubscriptionMapper mapper, CompanyService companyService,
                                         JobPositionService jobPositionService) {
        this.mapper = mapper;
        this.companyService = companyService;
        this.jobPositionService = jobPositionService;
    }

    @Transactional(rollbackFor = Exception.class)
    public void subscribe(Long userId, ExperienceSubscriptionReq req) {
        String type = normalize(req);
        if (userId == null) throw invalid("请先登录");
        if ("company".equals(type)) {
            CompanyDO company = companyService.find(req.getTargetId());
            if (company == null || company.getEnabled() == null || company.getEnabled() != 1) {
                throw invalid("公司不存在或已停用，无法订阅");
            }
        } else {
            JobPositionDO position = jobPositionService.find(req.getTargetId());
            if (position == null || position.getEnabled() == null || position.getEnabled() != 1) {
                throw invalid("岗位不存在或已停用，无法订阅");
            }
        }
        mapper.activate(userId, type, req.getTargetId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void unsubscribe(Long userId, ExperienceSubscriptionReq req) {
        mapper.deactivate(userId, normalize(req), req.getTargetId());
    }

    public List<ExperienceSubscriptionDTO> mine(Long userId) {
        List<ExperienceSubscriptionDTO> result = new ArrayList<>();
        for (ExperienceSubscriptionDO row : mapper.listActive(userId)) {
            ExperienceSubscriptionDTO dto = new ExperienceSubscriptionDTO();
            dto.setTargetType(row.getTargetType());
            dto.setTargetId(row.getTargetId());
            dto.setSubscribedAt(row.getSubscribedAt());
            if ("company".equals(row.getTargetType())) {
                CompanyDO target = companyService.find(row.getTargetId());
                dto.setName(target == null ? "已删除公司" : target.getCompanyName());
                dto.setEnabled(target != null && target.getEnabled() != null && target.getEnabled() == 1);
            } else {
                JobPositionDO target = jobPositionService.find(row.getTargetId());
                dto.setName(target == null ? "已删除岗位" : target.getPositionName());
                dto.setEnabled(target != null && target.getEnabled() != null && target.getEnabled() == 1);
            }
            result.add(dto);
        }
        return result;
    }

    private String normalize(ExperienceSubscriptionReq req) {
        if (req == null || req.getTargetId() == null || req.getTargetId() <= 0) {
            throw invalid("订阅目标不能为空");
        }
        String type = req.getTargetType() == null ? "" : req.getTargetType().trim().toLowerCase();
        if (!"company".equals(type) && !"job_position".equals(type)) {
            throw invalid("订阅目标类型只能是公司或岗位");
        }
        req.setTargetType(type);
        return type;
    }

    private RuntimeException invalid(String message) {
        return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
    }
}

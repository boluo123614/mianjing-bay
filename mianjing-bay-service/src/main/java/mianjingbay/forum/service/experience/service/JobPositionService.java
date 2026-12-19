package mianjingbay.forum.service.experience.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import mianjingbay.forum.api.model.enums.experience.JobCategoryEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.JobPositionDTO;
import mianjingbay.forum.api.model.vo.experience.JobPositionSaveReq;
import mianjingbay.forum.service.experience.repository.entity.JobPositionDO;
import mianjingbay.forum.service.experience.repository.mapper.JobPositionMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceSearchOutboxMapper;
import mianjingbay.forum.service.experience.support.ExperienceNameNormalizer;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class JobPositionService {
    private final JobPositionMapper jobPositionMapper;

    private final ExperienceSearchOutboxMapper searchOutbox;

    public JobPositionService(JobPositionMapper jobPositionMapper, ExperienceSearchOutboxMapper searchOutbox) {
        this.searchOutbox = searchOutbox;
        this.jobPositionMapper = jobPositionMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public JobPositionDTO save(JobPositionSaveReq req) {
        if (req == null || req.getName() == null || req.getName().trim().isEmpty()) {
            throw invalid("岗位名称不能为空");
        }
        JobCategoryEnum category = JobCategoryEnum.fromCode(req.getCategoryCode());
        if (category == null) {
            throw invalid("岗位大类无效");
        }
        String display = req.getName().trim();
        String normalized = ExperienceNameNormalizer.normalize(display);
        if (normalized.isEmpty() || display.length() > 120 || normalized.length() > 160) {
            throw invalid("岗位名称长度不合法");
        }
        JobPositionDO same = jobPositionMapper.selectOne(Wrappers.<JobPositionDO>lambdaQuery()
                .eq(JobPositionDO::getNormalizedName, normalized));
        if (req.getId() != null) {
            JobPositionDO stored = jobPositionMapper.selectById(req.getId());
            if (stored == null) {
                throw invalid("岗位不存在");
            }
            if (same != null && !same.getId().equals(stored.getId())) {
                throw duplicate();
            }
            boolean reindex = !display.equals(stored.getPositionName()) || !category.getCode().equals(stored.getCategoryCode());
            stored.setPositionName(display);
            stored.setNormalizedName(normalized);
            stored.setCategoryCode(category.getCode());
            if (req.getEnabled() != null) {
                stored.setEnabled(req.getEnabled() ? 1 : 0);
            }
            try {
                jobPositionMapper.updateById(stored);
            } catch (DuplicateKeyException conflict) {
                throw duplicate();
            }
            if (reindex) searchOutbox.refreshJobPosition(stored.getId());
            return toDto(stored);
        }
        if (same != null) {
            throw duplicate();
        }
        JobPositionDO created = new JobPositionDO();
        created.setPositionName(display);
        created.setNormalizedName(normalized);
        created.setCategoryCode(category.getCode());
        created.setEnabled(req.getEnabled() == null || req.getEnabled() ? 1 : 0);
        try {
            jobPositionMapper.insert(created);
        } catch (DuplicateKeyException conflict) {
            throw duplicate();
        }
        return toDto(created);
    }

    public List<JobPositionDTO> list(boolean enabledOnly) {
        List<JobPositionDO> rows = jobPositionMapper.selectList(Wrappers.<JobPositionDO>lambdaQuery()
                .eq(enabledOnly, JobPositionDO::getEnabled, 1)
                .orderByAsc(JobPositionDO::getPositionName)
                .orderByAsc(JobPositionDO::getId));
        List<JobPositionDTO> result = new ArrayList<>(rows.size());
        for (JobPositionDO row : rows) {
            result.add(toDto(row));
        }
        return result;
    }

    public JobPositionDO find(Long id) {
        return id == null ? null : jobPositionMapper.selectById(id);
    }

    private JobPositionDTO toDto(JobPositionDO row) {
        JobPositionDTO dto = new JobPositionDTO();
        dto.setId(row.getId());
        dto.setName(row.getPositionName());
        dto.setCategoryCode(row.getCategoryCode());
        JobCategoryEnum category = JobCategoryEnum.fromCode(row.getCategoryCode());
        dto.setCategoryLabel(category == null ? row.getCategoryCode() : category.getLabel());
        dto.setEnabled(row.getEnabled() != null && row.getEnabled() == 1);
        return dto;
    }

    private RuntimeException duplicate() {
        return invalid("岗位名称已存在，请选择已有岗位或使用可区分的名称");
    }

    private RuntimeException invalid(String message) {
        return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
    }
}

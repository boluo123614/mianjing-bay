package mianjingbay.forum.service.experience.service;

import mianjingbay.forum.service.experience.repository.mapper.ExperienceSearchOutboxMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Durable search event written in the same transaction as the experience change. */
@Service
public class ExperienceSearchOutboxService {
    private final ExperienceSearchOutboxMapper mapper;

    public ExperienceSearchOutboxService(ExperienceSearchOutboxMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void enqueue(Long articleId, Long businessVersion) {
        mapper.insertEvent(articleId, businessVersion);
    }
}

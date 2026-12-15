package mianjingbay.forum.service.experience.notify;

import mianjingbay.forum.api.model.enums.NotifyStatEnum;
import mianjingbay.forum.api.model.enums.NotifyTypeEnum;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceNotifyDeliveryMapper;
import mianjingbay.forum.service.notify.repository.dao.NotifyMsgDao;
import mianjingbay.forum.service.notify.repository.entity.NotifyMsgDO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** One recipient is one independent transaction, so partial batch failures are replay-safe. */
@Service
public class ExperienceNotificationDeliveryService {
    private final ExperienceNotifyDeliveryMapper deliveries;
    private final NotifyMsgDao notifyMsgDao;

    public ExperienceNotificationDeliveryService(ExperienceNotifyDeliveryMapper deliveries, NotifyMsgDao notifyMsgDao) {
        this.deliveries = deliveries;
        this.notifyMsgDao = notifyMsgDao;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public NotifyMsgDO deliver(Long eventId, Long articleId, Long userId, Long authorId, String message) {
        if (deliveries.insertIgnore(eventId, articleId, userId) == 0) {
            return null;
        }
        Long deliveryId = deliveries.selectId(articleId, userId);
        NotifyMsgDO msg = new NotifyMsgDO().setRelatedId(articleId)
                .setNotifyUserId(userId).setOperateUserId(authorId)
                .setType(NotifyTypeEnum.SYSTEM.getType())
                .setState(NotifyStatEnum.UNREAD.getStat()).setMsg(message);
        if (!notifyMsgDao.save(msg) || msg.getId() == null) {
            throw new IllegalStateException("could not persist subscription notification");
        }
        if (deliveries.attachMessage(deliveryId, msg.getId()) != 1) {
            throw new IllegalStateException("could not attach subscription delivery");
        }
        return msg;
    }
}

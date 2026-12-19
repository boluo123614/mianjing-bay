package mianjingbay.forum.service.notify.service.impl;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NotifyConnectionTest {
    @Test
    void disconnectWithoutDestinationOnlyRemovesThatTab() {
        NotifyServiceImpl service = new NotifyServiceImpl();
        ReqInfoContext.ReqInfo user = new ReqInfoContext.ReqInfo();
        user.setUserId(7L);
        user.setSession("shared");
        for (String id : new String[]{"one", "two", "two"}) {
            StompHeaderAccessor sub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
            sub.setUser(user);
            sub.setSessionId(id);
            sub.setDestination("/user/msg");
            service.notifyChannelMaintain(sub);
        }
        @SuppressWarnings("unchecked")
        Map<Long, Map<String, String>> connections = (Map<Long, Map<String, String>>)
                ReflectionTestUtils.getField(service, "connections");
        assertEquals(2, connections.get(7L).size());
        for (String id : new String[]{"one", "one", "two"}) {
            StompHeaderAccessor end = StompHeaderAccessor.create(StompCommand.DISCONNECT);
            end.setUser(user);
            end.setSessionId(id);
            service.notifyChannelMaintain(end);
            if ("one".equals(id)) assertEquals("shared", connections.get(7L).get("two"));
        }
        assertTrue(connections.isEmpty());
    }
}

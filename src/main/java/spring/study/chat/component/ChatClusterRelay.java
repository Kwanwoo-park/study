package spring.study.chat.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.*;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.support.*;
import org.springframework.util.MimeTypeUtils;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fan out the serialized application message before the local broker resolves user destinations.
 * Subscriptions and membership checks remain local. Never relay client or resolved session headers.
 */
@Slf4j
@RequiredArgsConstructor
public class ChatClusterRelay implements ChannelInterceptor, MessageListener {
    private static final String RELAYED=ChatClusterRelay.class.getName();
    private static final Pattern ROOM=Pattern.compile("/sub/chat/room/[a-zA-Z0-9_-]{1,128}");
    private static final Pattern AUDIO=Pattern.compile("/user/([^/]+)/queue/audio-call");
    private final String instance=UUID.randomUUID().toString();
    private final ObjectMapper json=new ObjectMapper();
    private final StringRedisTemplate redis;
    private final MessageChannel broker;
    private final SimpUserRegistry users;
    private final String topic;
    public record Delivery(String source,String destination,String session,byte[] payload) {}

    private boolean target(String destination) {
        return destination!=null && (ROOM.matcher(destination).matches() || AUDIO.matcher(destination).matches());
    }

    // With several devices signed in, never let a session-specific signal fall back to every device.
    private boolean local(String destination,String session) {
        Matcher matcher = AUDIO.matcher(destination);
        if (!matcher.matches() || session==null) return true;
        SimpUser user = users.getUser(matcher.group(1).replace("%2F","/"));
        return user!=null && user.getSession(session)!=null;
    }

    @Override
    public Message<?> preSend(Message<?> message,MessageChannel channel) {
        MessageHeaders headers = message.getHeaders();
        String destination=SimpMessageHeaderAccessor.getDestination(headers);
        if (!target(destination) || headers.containsKey(RELAYED)
                || SimpMessageHeaderAccessor.getMessageType(headers)!=SimpMessageType.MESSAGE) return message;
        String session=SimpMessageHeaderAccessor.getSessionId(headers);
        if (!(message.getPayload() instanceof byte[] payload)) throw new MessageDeliveryException("Expected serialized STOMP payload");
        try {
            redis.convertAndSend(topic,json.writeValueAsString(new Delivery(instance,destination,session,payload)));
        } catch(com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new MessageDeliveryException(message,"Unable to encode chat frame",failure);
        }
        return local(destination,session)?message:null;
    }

    @Override
    public void onMessage(org.springframework.data.redis.connection.Message raw,byte[] pattern) {
        try {
            Delivery event = json.readValue(raw.getBody(),Delivery.class);
            if (instance.equals(event.source()) || !target(event.destination()) || !local(event.destination(),event.session())) return;
            SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
            headers.setDestination(event.destination());
            headers.setContentType(MimeTypeUtils.APPLICATION_JSON);
            if (event.session()!=null) headers.setSessionId(event.session());
            headers.setHeader(RELAYED,true);
            broker.send(MessageBuilder.createMessage(event.payload(),headers.getMessageHeaders()));
        } catch (Exception failure) {
            log.warn("채팅 실시간 전달 실패 {}",failure.getClass().getSimpleName());
        }
    }
}

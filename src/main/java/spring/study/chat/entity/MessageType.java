package spring.study.chat.entity;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum MessageType {
    // Stored by ordinal in message.type. Append new types at the end.
    ENTER("enter"), TALK("talk"), IMAGE("image"), QUIT("quit"), CALL("call");

    private String value;
}

package com.relay.workflow;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModelAdvisorTest {
    @SuppressWarnings("unchecked")
    @Test void noModelUsesOfflineCapability(){
        ObjectProvider<ChatClient.Builder> provider=mock(ObjectProvider.class);
        assertEquals("offline",new ModelAdvisor(provider,"none").review("planning","synthetic requirement").get("mode"));
        verifyNoInteractions(provider);
    }
    @SuppressWarnings("unchecked")
    @Test void typedModelAdviceIsRecorded(){
        ObjectProvider<ChatClient.Builder> provider=mock(ObjectProvider.class);
        ChatClient.Builder builder=mock(ChatClient.Builder.class);
        ChatClient client=mock(ChatClient.class,RETURNS_DEEP_STUBS);
        when(provider.getIfAvailable()).thenReturn(builder);when(builder.build()).thenReturn(client);
        when(client.prompt().system(anyString()).user(anyString()).call().entity(ModelAdvisor.Advice.class))
            .thenReturn(new ModelAdvisor.Advice(List.of("risk"),List.of("question"),List.of("review")));
        var result=new ModelAdvisor(provider,"openai").review("requirements","synthetic requirement");
        assertEquals("spring-ai",result.get("mode"));
        assertEquals(List.of("risk"),result.get("risks"));
    }
    @SuppressWarnings("unchecked")
    @Test void invalidTypedAdviceFallsBack(){
        ObjectProvider<ChatClient.Builder> provider=mock(ObjectProvider.class);
        ChatClient.Builder builder=mock(ChatClient.Builder.class);ChatClient client=mock(ChatClient.class,RETURNS_DEEP_STUBS);
        when(provider.getIfAvailable()).thenReturn(builder);when(builder.build()).thenReturn(client);
        when(client.prompt().system(anyString()).user(anyString()).call().entity(ModelAdvisor.Advice.class))
            .thenReturn(new ModelAdvisor.Advice(null,List.of(),List.of()));
        assertEquals("fallback",new ModelAdvisor(provider,"openai").review("planning","synthetic requirement").get("mode"));
    }
}

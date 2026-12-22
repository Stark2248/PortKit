package local.portkit.service;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Service;

@Service
public class MonitorService {
    private final ConfigurableApplicationContext context;
    private final AtomicBoolean stopping=new AtomicBoolean();

    MonitorService(ConfigurableApplicationContext context) { this.context=context; }

    public String status() { return stopping.get()?"stopping":"portkit-monitor"; }

    public boolean beginShutdown() { return stopping.compareAndSet(false,true); }
    public void cancelShutdown() { stopping.set(false); }

    public void closeAsync() {
        Thread.ofPlatform().daemon(false).name("portkit-exit").start(context::close);
    }
}

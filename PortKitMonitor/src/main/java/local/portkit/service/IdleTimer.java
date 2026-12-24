package local.portkit.service;

import java.util.regex.Pattern;

record IdleTimer(String started,String counters,boolean busy,long since,long at,int minutes) {
    private static final Pattern DEVICE=Pattern.compile("(?m)^\\s*(eth\\d+):\\s+(\\d+)\\s");
    private static final Pattern CLIENT=Pattern.compile("(?m)^\\s*\\d+:\\s+(\\p{XDigit}+):(\\p{XDigit}{4})\\s+\\S+\\s+01\\s");
    long remaining() { return Math.max(0,minutes*60000L-(at-since)); }

    static IdleTimer sample(IdleTimer last,String started,String metrics,int port,long now) {
        return sample(last,started,metrics,port,now,last==null?60:last.minutes());
    }

    static IdleTimer sample(IdleTimer last,String started,String metrics,int port,long now,int minutes) {
        var devices=DEVICE.matcher(metrics);
        var counters=new StringBuilder();
        while(devices.find()) counters.append(devices.group(1)).append(':').append(devices.group(2)).append(',');
        if(counters.isEmpty() || !metrics.contains("local_address"))
            throw new IllegalStateException("Network metrics unavailable");
        // RedisInsight connects to 127.0.0.1 inside the container. Browser traffic still updates eth0.
        boolean busy=CLIENT.matcher(metrics).results().anyMatch(m->Integer.parseInt(m.group(2),16)==port &&
            !(port==6379 && "0100007F".equalsIgnoreCase(m.group(1))));
        boolean reset=last==null || busy || !started.equals(last.started) ||
            !last.counters.contentEquals(counters) || now<last.at || now-last.at>90000 || minutes!=last.minutes();
        return new IdleTimer(started,counters.toString(),busy,reset?now:last.since,now,minutes);
    }
}

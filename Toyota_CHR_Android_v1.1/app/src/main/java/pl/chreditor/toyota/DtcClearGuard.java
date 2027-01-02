package pl.chreditor.toyota;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One-shot, native acknowledgement and fresh zero-speed/RPM checks.
 * No Android dependency: usable in JVM self-tests. All calls on the Activity UI thread.
 */
public final class DtcClearGuard {
    private static final long APPROVAL_MS=15000, PID_AGE_MS=8000, SCAN_AGE_MS=120000;
    private long approvedUntil=-1, approvedAt=-1, speedAt=-1, rpmAt=-1, storedAt=-1;
    private boolean isoCan=false;
    private String pending=null;
    private final StringBuilder buffer=new StringBuilder();

    public boolean canProtocol(){return isoCan;}
    public boolean busy(){return pending!=null;}
    public boolean begin(String command){
        if(pending!=null)return false;
        pending=command;buffer.setLength(0);
        if("ATDP".equals(command)){isoCan=false;}
        if("03".equals(command))storedAt=-1;
        if("010D".equals(command))speedAt=-1;
        if("010C".equals(command))rpmAt=-1;
        return true;
    }
    public void receive(String chunk,long now){
        if(pending==null)return;
        buffer.append(chunk);
        if(buffer.length()>20000){pending=null;buffer.setLength(0);revoke();storedAt=-1;isoCan=false;return;}
        int end=buffer.indexOf(">");
        if(end<0)return;
        String raw=buffer.substring(0,end),command=pending;
        pending=null;buffer.setLength(0);
        if("ATDP".equals(command)){String txt=raw.toUpperCase(Locale.ROOT);isoCan=txt.matches("(?s).*ISO\\s*15765[- ]?4.*")&&txt.contains("CAN");}
        else if("03".equals(command)&&isoCan&&positiveStoredCodes(raw))storedAt=now;
        if(approvedUntil>=now&&approvedAt>=0){
            if("010D".equals(command)&&zeroReply(raw,"410D00","410D",1))speedAt=now;
            else if("010C".equals(command)&&zeroReply(raw,"410C0000","410C",2))rpmAt=now;
        }
    }
    public boolean eligible(long now){return isoCan&&!busy()&&storedAt>=0&&now>=storedAt&&now-storedAt<SCAN_AGE_MS;}
    public boolean approve(long now){
        revoke();if(!eligible(now))return false;
        approvedAt=now;approvedUntil=now+APPROVAL_MS;return true;
    }
    /** Consumes permission regardless of success; no retries from this approval. */
    public boolean consume(long now){
        boolean allowed=eligible(now)&&approvedAt>=0&&now<=approvedUntil
            &&speedAt>=approvedAt&&rpmAt>=approvedAt&&now>=speedAt&&now>=rpmAt
            &&now-speedAt<=PID_AGE_MS&&now-rpmAt<=PID_AGE_MS;
        revoke();storedAt=-1;return allowed;
    }
    public void revoke(){approvedAt=-1;approvedUntil=-1;speedAt=-1;rpmAt=-1;}
    private static boolean zeroReply(String raw,String exact,String prefix,int bytes){
        boolean seen=false;
        for(String line:raw.toUpperCase(Locale.ROOT).split("[\\r\\n>]+")){
            String v=line.trim().replaceFirst("^SEARCHING\\.{3}\\s*","").replaceAll("\\s","");
            if(v.isEmpty()||v.equals("01"+prefix.substring(2)))continue;
            // Do not ignore a malformed or conflicting ECU response.
            if(!v.equals(exact))return false;
            seen=true;
        }
        return seen;
    }
    static boolean positiveStoredCodes(String raw){
        boolean any=false;
        List<String> messages=new ArrayList<>();
        int remaining=-1,seq=0;StringBuilder assembled=new StringBuilder();
        for(String l:raw.toUpperCase(Locale.ROOT).split("[\\r\\n>]+")){
            String line=l.trim().replaceFirst("^SEARCHING\\.{3}\\s*","").replaceAll("\\s","");
            if(line.isEmpty()||line.equals("03"))continue;
            if(line.matches("[0-9A-F]{3}")){
                if(remaining>=0)return false;remaining=Integer.parseInt(line,16);if(remaining<2)return false;seq=0;assembled.setLength(0);continue;
            }
            if(line.contains(":")){
                String[] parts=line.split(":",2);
                if(remaining<0||!parts[0].matches("[0-9A-F]{1,3}")||Integer.parseInt(parts[0],16)!=seq++||!parts[1].matches("([0-9A-F]{2})+"))return false;
                assembled.append(parts[1]);remaining-=parts[1].length()/2;
                if(remaining<0)return false;if(remaining==0){messages.add(assembled.toString());remaining=-1;}continue;
            }
            if(remaining>=0||!line.matches("([0-9A-F]{2})+"))return false;
            messages.add(line);
        }
        if(remaining>=0||messages.isEmpty())return false;
        for(String msg:messages){
            if(!msg.startsWith("43")||msg.length()<4)return false;
            int n=Integer.parseInt(msg.substring(2,4),16),end=4+4*n;
            if(msg.length()<end||(msg.length()-end)%4!=0||!msg.substring(end).matches("0*"))return false;
            for(int i=4;i<end;i+=4)if(msg.substring(i,i+4).equals("0000"))return false;
            if(n>0)any=true;
        }
        return any;
    }
}

package pl.chreditor.toyota;
import java.util.*;
/** Native independent allowlist. Only standard read queries; Mode 04 stays separate. */
public final class ReadCommandPolicy {
    private static final Set<String> PIDS=new HashSet<>(Arrays.asList("0D","0C","05","5C","42","2F","0B","33","0F","04","11","5E","10","46","1F","5B","06","07"));
    private static final Set<String> STATIC=new HashSet<>(Arrays.asList("ATZ","ATE0","ATL0","ATS1","ATH0","ATSP0","ATDP","0100","0120","0140","03","07","0A"));
    static boolean allowed(String cmd,boolean can) {
        if(cmd==null)return false;
        if(STATIC.contains(cmd))return true;
        if(cmd.matches("01[0-9A-F]{2}"))return PIDS.contains(cmd.substring(2));
        if(can&&cmd.matches("01[0-9A-F]{4}")){
            String a=cmd.substring(2,4),b=cmd.substring(4);
            return !a.equals(b)&&PIDS.contains(a)&&PIDS.contains(b);
        }
        return false;
    }
}

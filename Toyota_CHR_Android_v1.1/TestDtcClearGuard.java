package pl.chreditor.toyota;
public class TestDtcClearGuard {
 static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
 static void query(DtcClearGuard g,String c,String raw,long t){check(g.begin(c),"begin "+c);g.receive(raw+">",t);}
 static DtcClearGuard scanned(){
   DtcClearGuard g=new DtcClearGuard();
   query(g,"ATDP","AUTO, ISO 15765-4 (CAN 11/500)",100);
   query(g,"03","43 01 01 33",200);
   return g;
 }
 public static void main(String[] args){
   check(ReadCommandPolicy.allowed("010D0C",true),"CAN pair");
   check(!ReadCommandPolicy.allowed("010D0C",false),"not CAN");
   check(!ReadCommandPolicy.allowed("010D0D",true),"duplicate");
   check(!ReadCommandPolicy.allowed("010DFF",true),"unknown PID");
   check(!ReadCommandPolicy.allowed("04",true),"clear excluded");
   check(!ReadCommandPolicy.allowed("22115C",true),"unknown extended DID excluded");
   check(!ReadCommandPolicy.allowed("221154",true),"OEM test excluded from regular path");
   check(ReadCommandPolicy.allowed("015C",true),"standard oil allowed");
   check(ReadCommandPolicy.allowed("015B",true),"standard hybrid PID allowed");
   check(ReadCommandPolicy.allowed("0110",true),"MAF allowed");

  DtcClearGuard g=scanned();
  check(!g.consume(300),"no user approval");
  g=scanned();check(g.approve(300),"approved");query(g,"010D","41 0D 03",400);query(g,"010C","41 0C 00 00",500);check(!g.consume(600),"moving blocked");
  g=scanned();check(g.approve(300),"approved");query(g,"010D","41 0D 00",400);query(g,"010C","41 0C 00 01",500);check(!g.consume(600),"running blocked");
  g=scanned();check(g.approve(300),"approved");query(g,"010D","41 0D 00\r41 0D 01",400);query(g,"010C","41 0C 00 00",500);check(!g.consume(600),"ambiguous blocked");
  g=scanned();check(g.approve(300),"approved");query(g,"010D","41 0D 00",400);query(g,"010C","41 0C 00 00",500);check(!g.consume(9000),"stale PID blocked");
  g=scanned();check(g.approve(300),"approved");query(g,"010D","41 0D 00",400);query(g,"010C","41 0C 00 00",500);check(g.consume(600),"zero values allowed");check(!g.consume(601),"single use");
  g=scanned();check(!g.approve(130000),"stale scan blocked");
  g=new DtcClearGuard();query(g,"ATDP","ISO 9141-2",100);query(g,"03","43 01 01 33",200);check(!g.approve(300),"non CAN blocked");
  check(DtcClearGuard.positiveStoredCodes("00A\r0: 43 04 01 33 02 00\r1: D0 16 01 01"),"multi frame");
  check(!DtcClearGuard.positiveStoredCodes("43 02 01 33"),"truncation");
  check(!DtcClearGuard.positiveStoredCodes("43 00"),"no stored DTC");
  check(!DtcClearGuard.positiveStoredCodes("43 01 01 33\rNO DATA"),"partial response");
  System.out.println("PASS: native clear guard, fresh zero, stale, movement/running, protocol, malformed, single use");
 }
}

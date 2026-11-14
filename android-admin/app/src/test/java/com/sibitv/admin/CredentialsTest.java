package com.sibitv.admin;
import org.junit.Test;
import static org.junit.Assert.*;
public class CredentialsTest {
    @Test public void pinsAreExactlyFourAsciiDigits(){for(int i=0;i<1000;i++)assertTrue(Credentials.isPin(Credentials.password()));}
    @Test public void leadingZeroIsPreserved(){assertTrue(Credentials.isPin("0007"));assertFalse(Credentials.isPin("123"));assertFalse(Credentials.isPin("12345"));assertFalse(Credentials.isPin("12a4"));assertFalse(Credentials.isPin("۱۲۳۴"));}
    @Test public void machineTokensStayLong(){assertEquals(36,Credentials.random().length());}
}

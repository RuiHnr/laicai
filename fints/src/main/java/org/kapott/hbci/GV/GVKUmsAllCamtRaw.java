package org.kapott.hbci.GV;

import java.util.Properties;

import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUtilsInternal;
import org.kapott.hbci.status.HBCIMsgStatus;

/**
 * Fetches statements as camt.052 like GVKUmsAllCamt, but hands over the XML unparsed. The library's
 * parser relies on JAXB, which doesn't exist on Android. hbci4j finds this class by its name and
 * package, so neither may change.
 */
public class GVKUmsAllCamtRaw extends GVKUmsAllCamt {
    public static String getLowlevelName() {
        return GVKUmsAllCamt.getLowlevelName();
    }

    public GVKUmsAllCamtRaw(HBCIHandler handler) {
        super(handler);
    }

    @Override
    protected void extractResults(HBCIMsgStatus status, String header, int idx) {
        Properties data = status.getData();
        GVRKUms result = (GVRKUms) jobResult;
        for (int i = 0; ; i++) {
            String booked = data.getProperty(header + ".booked." + HBCIUtilsInternal.withCounter("message", i));
            if (booked == null) break;
            result.camtBooked.add(booked);
        }
    }
}

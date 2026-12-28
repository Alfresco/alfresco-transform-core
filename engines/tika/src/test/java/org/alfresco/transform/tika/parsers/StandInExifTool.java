/*
 * #%L
 * Alfresco Transform Core
 * %%
 * Copyright (C) 2005 - 2026 Alfresco Software Limited
 * %%
 * This file is part of the Alfresco software.
 * -
 * If the software was purchased under a paid Alfresco license, the terms of
 * the paid license agreement will prevail.  Otherwise, the software is
 * provided under the following open source license terms:
 * -
 * Alfresco is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * -
 * Alfresco is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 * -
 * You should have received a copy of the GNU Lesser General Public License
 * along with Alfresco. If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */
package org.alfresco.transform.tika.parsers;

import java.nio.file.Path;
import java.util.Set;

/**
 * Builds an {@link ExifToolParser} that runs a shell script in place of ExifTool, so a test can control what ExifTool reports without it being installed.
 */
public final class StandInExifTool
{
    private StandInExifTool()
    {}

    /**
     * @param script
     *            a shell script that prints lines as {@code exiftool -args -G1} does, such as {@code -XMP-dc:Creator=John Smith}
     * @param tags
     *            the ExifTool tags the parser captures
     */
    public static ExifToolParser parser(Path script, Set<String> tags)
    {
        return new ExifToolParser(null, tags, externalParser -> {
            externalParser.putArray("checkCommandLine").add("sh").add(script.toString());
            externalParser.putArray("commandLine").add("sh").add(script.toString()).add("${INPUT_FILE}");
        });
    }
}

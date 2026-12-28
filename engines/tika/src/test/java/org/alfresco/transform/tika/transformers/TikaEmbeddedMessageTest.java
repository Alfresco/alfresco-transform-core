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
package org.alfresco.transform.tika.transformers;

import static java.nio.charset.StandardCharsets.UTF_8;

import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.alfresco.transform.common.Mimetype.MIMETYPE_TEXT_PLAIN;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

/**
 * An Outlook message inside an archive is read by the auto detect parser, not by {@link Tika#officeParser}, so it must also get the selected headers (such as the Recipients) written before its body.
 */
class TikaEmbeddedMessageTest
{
    @Test
    void testAnArchivedOutlookMessageKeepsItsHeaders() throws Exception
    {
        ByteArrayOutputStream text = new ByteArrayOutputStream();

        new Tika().transform(Tika.packageParser, null, new ByteArrayInputStream(zip("quick.msg")), text,
                new String[]{Tika.TARGET_MIMETYPE + MIMETYPE_TEXT_PLAIN, Tika.TARGET_ENCODING + "UTF-8",
                        Tika.INCLUDE_CONTENTS});

        // Inside an archive the headers are indented differently than in a message on its own, so the parts are checked separately
        String content = text.toString(UTF_8);
        assertTrue(content.contains("Recipients")
                && content.contains("mark.rogers@alfresco.com; speedy@quick.com; mrquick@nowhere.com"),
                () -> "The message headers are missing from: " + content);
        assertTrue(content.contains("The quick brown fox jumps over the lazy dogs"),
                () -> "The message body is missing from: " + content);
    }

    private static byte[] zip(String name) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = TikaEmbeddedMessageTest.class.getClassLoader().getResourceAsStream(name);
                ZipOutputStream zip = new ZipOutputStream(bytes))
        {
            zip.putNextEntry(new ZipEntry(name));
            in.transferTo(zip);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}

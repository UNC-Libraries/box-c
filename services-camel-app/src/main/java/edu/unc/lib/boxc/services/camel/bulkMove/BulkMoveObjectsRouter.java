package edu.unc.lib.boxc.services.camel.bulkMove;

import org.apache.camel.BeanInject;
import org.apache.camel.builder.RouteBuilder;
import org.slf4j.Logger;

import static org.apache.camel.LoggingLevel.DEBUG;
import static org.slf4j.LoggerFactory.getLogger;

/**
 * Route which executes requests to perform bulk move objects
 *
 * @author krwong
 *
 */
public class BulkMoveObjectsRouter extends RouteBuilder {
    private static final Logger log = getLogger(BulkMoveObjectsRouter.class);

    @BeanInject("bulkMoveObjectsProcessor")
    private BulkMoveObjectsProcessor bulkMoveObjectsProcessor;

    @Override
    public void configure() {
        from("{{cdr.bulkmove.stream.camel}}")
                .routeId("BulkMoveObjects")
                .log(DEBUG, log, "Received bulk move objects message")
                .bean(bulkMoveObjectsProcessor);
    }
}

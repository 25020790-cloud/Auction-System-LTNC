package client.auction;

import javafx.fxml.FXML;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontendFxmlContractTest {
    private static final List<String> VIEW_RESOURCES = List.of(
            "/client/views/login/login-view.fxml",
            "/client/views/register/register-view.fxml",
            "/client/views/admin/admin-view.fxml",
            "/client/views/auction/auction-view.fxml",
            "/client/views/auction/auction-detail-view.fxml",
            "/client/views/seller/seller-product-view.fxml");

    @Test
    void everyViewHasAControllerAndValidFxmlBindings() throws Exception {
        for (String viewResource : VIEW_RESOURCES) {
            URL viewUrl = getClass().getResource(viewResource);
            assertNotNull(viewUrl, "Missing FXML view: " + viewResource);

            Document document = parse(viewUrl);
            String fxmlNamespace = document.getDocumentElement().lookupNamespaceURI("fx");
            assertNotNull(fxmlNamespace, "Missing fx namespace in " + viewResource);
            String controllerName = document.getDocumentElement()
                    .getAttributeNS(fxmlNamespace, "controller");
            assertTrue(!controllerName.isBlank(), "Missing controller in " + viewResource);

            Class<?> controller = Class.forName(controllerName);
            assertFxmlBindingsExist(document, controller, fxmlNamespace, viewResource);
            assertReferencedResourcesExist(document, viewUrl, viewResource);
        }
    }

    @Test
    void auctionListDetailRouteResolvesToTheDetailView() {
        URL detailView = AuctionListController.class.getResource(
                AuctionListController.AUCTION_DETAIL_VIEW_RESOURCE);

        assertNotNull(detailView, "Auction detail navigation target must exist");
    }

    @Test
    void sellerFormExposesProductAndAuctionCreationActions() throws Exception {
        URL formUrl = getClass().getResource("/client/views/seller/seller-product-view.fxml");
        assertNotNull(formUrl, "Seller auction form must exist");
        Document document = parse(formUrl);
        String fxmlNamespace = document.getDocumentElement().lookupNamespaceURI("fx");

        assertTrue(hasElementWithFxmlId(document, fxmlNamespace, "itemNameField"));
        assertTrue(hasElementWithFxmlId(document, fxmlNamespace, "categoryComboBox"));
        assertTrue(hasElementWithFxmlId(document, fxmlNamespace, "startingPriceField"));
        assertTrue(hasElementWithFxmlId(document, fxmlNamespace, "startDatePicker"));
        assertTrue(hasElementWithFxmlId(document, fxmlNamespace, "endDatePicker"));
        assertTrue(hasAction(document, "#handleCreateAuction"));
        assertTrue(hasAction(document, "#handleCancel"));
    }

    private boolean hasElementWithFxmlId(
            Document document, String fxmlNamespace, String expectedId) {
        NodeList elements = document.getElementsByTagName("*");
        for (int index = 0; index < elements.getLength(); index++) {
            if (expectedId.equals(getAttribute(elements.item(index), fxmlNamespace, "id"))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasAction(Document document, String expectedAction) {
        NodeList elements = document.getElementsByTagName("*");
        for (int index = 0; index < elements.getLength(); index++) {
            if (expectedAction.equals(getAttribute(elements.item(index), null, "onAction"))) {
                return true;
            }
        }
        return false;
    }

    private Document parse(URL viewUrl) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);

        try (InputStream input = viewUrl.openStream()) {
            return factory.newDocumentBuilder().parse(input);
        }
    }

    private void assertFxmlBindingsExist(
            Document document, Class<?> controller, String fxmlNamespace,
            String viewResource) {
        NodeList elements = document.getElementsByTagName("*");
        for (int index = 0; index < elements.getLength(); index++) {
            Node element = elements.item(index);
            String fieldName = getAttribute(element, fxmlNamespace, "id");
            if (!fieldName.isBlank()) {
                assertTrue(hasFxmlField(controller, fieldName),
                        "No @FXML field '" + fieldName + "' in " + controller.getName()
                                + " for " + viewResource);
            }

            String action = getAttribute(element, null, "onAction");
            if (action.startsWith("#")) {
                String handlerName = action.substring(1);
                assertTrue(hasHandler(controller, handlerName),
                        "No event handler '" + handlerName + "' in " + controller.getName()
                                + " for " + viewResource);
            }
        }
    }

    private String getAttribute(Node element, String namespace, String name) {
        NamedNodeMap attributes = element.getAttributes();
        for (int index = 0; index < attributes.getLength(); index++) {
            Node attribute = attributes.item(index);
            boolean matchesNamespace = namespace == null
                    ? attribute.getNamespaceURI() == null
                    : namespace.equals(attribute.getNamespaceURI());
            if (matchesNamespace && name.equals(attribute.getLocalName())) {
                return attribute.getNodeValue();
            }
        }
        return "";
    }

    private boolean hasFxmlField(Class<?> controller, String fieldName) {
        for (Class<?> type = controller; type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(fieldName);
                return Modifier.isPublic(field.getModifiers())
                        || field.isAnnotationPresent(FXML.class);
            } catch (NoSuchFieldException ignored) {
                // Continue with the superclass.
            }
        }
        return false;
    }

    private boolean hasHandler(Class<?> controller, String handlerName) {
        for (Class<?> type = controller; type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (handlerName.equals(method.getName())
                        && method.getParameterCount() <= 1
                        && (Modifier.isPublic(method.getModifiers())
                        || method.isAnnotationPresent(FXML.class))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void assertReferencedResourcesExist(
            Document document, URL viewUrl, String viewResource) throws Exception {
        NodeList elements = document.getElementsByTagName("*");
        for (int index = 0; index < elements.getLength(); index++) {
            NamedNodeMap attributes = elements.item(index).getAttributes();
            for (int attributeIndex = 0; attributeIndex < attributes.getLength(); attributeIndex++) {
                String value = attributes.item(attributeIndex).getNodeValue();
                if (value.startsWith("@") && value.length() > 1) {
                    URL resource = new URL(viewUrl, value.substring(1));
                    try (InputStream ignored = resource.openStream()) {
                        // Opening the resource verifies the relative FXML path resolves.
                    } catch (Exception exception) {
                        throw new AssertionError("Missing FXML resource '" + value + "' in "
                                + viewResource, exception);
                    }
                }
            }
        }
    }
}

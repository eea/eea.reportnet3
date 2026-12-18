package org.eea.ums.mapper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.eea.interfaces.vo.ums.UserRepresentationVO;
import org.junit.Test;
import org.keycloak.representations.idm.UserRepresentation;
import org.mapstruct.factory.Mappers;

/**
 * The user lookups must never return the Keycloak attributes (they contain the API keys).
 */
public class UserRepresentationMapperTest {

  private final UserRepresentationMapper mapper = Mappers.getMapper(UserRepresentationMapper.class);

  private UserRepresentation user() {
    UserRepresentation user = new UserRepresentation();
    user.setId("id-1");
    user.setUsername("user1");
    user.setEmail("user1@test.local");
    user.setFirstName("First");
    user.setLastName("Last");
    Map<String, List<String>> attributes = new HashMap<>();
    attributes.put("ApiKeys", Collections.singletonList("key,1,null"));
    attributes.put("visualTheme", Collections.singletonList("light"));
    user.setAttributes(attributes);
    return user;
  }

  @Test
  public void entityToClassDropsAttributes() {
    UserRepresentationVO vo = mapper.entityToClass(user());
    assertNull(vo.getAttributes());
    assertEquals("id-1", vo.getId());
    assertEquals("user1", vo.getUsername());
    assertEquals("user1@test.local", vo.getEmail());
    assertEquals("First", vo.getFirstName());
    assertEquals("Last", vo.getLastName());
  }

  @Test
  public void entityListToClassDropsAttributes() {
    List<UserRepresentationVO> vos = mapper.entityListToClass(Arrays.asList(user(), user()));
    assertEquals(2, vos.size());
    vos.forEach(vo -> assertNull(vo.getAttributes()));
  }
}

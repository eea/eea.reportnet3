package org.eea.ums.mapper;

import org.eea.interfaces.vo.ums.UserRepresentationVO;
import org.eea.mapper.IMapper;
import org.keycloak.representations.idm.UserRepresentation;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * The Interface UserRepresentationMapper.
 */
@Mapper(componentModel = "spring")
public interface UserRepresentationMapper
    extends IMapper<UserRepresentation, UserRepresentationVO> {

  /**
   * Entity to class. The Keycloak attributes are not copied: they hold the user's API keys
   * ("ApiKeys") and UI settings, and no caller of the user lookups needs them.
   *
   * @param entity the entity
   * @return the user representation VO
   */
  @Override
  @Mapping(target = "attributes", ignore = true)
  UserRepresentationVO entityToClass(UserRepresentation entity);

}
